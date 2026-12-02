package sync

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/andrew/fintrack/server/internal/accounts"
	"github.com/andrew/fintrack/server/internal/debts"
	"github.com/andrew/fintrack/server/internal/goals"
	"github.com/andrew/fintrack/server/internal/transactions"
	"github.com/andrew/fintrack/server/internal/transfers"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
)

const (
	statusApplied        = "applied"
	statusConflict       = "conflict"
	statusRejected       = "rejected"
	statusAlreadyApplied = "already_applied"

	staleUpdateWindow = 30 * 24 * time.Hour
)

var compositeEntities = map[string]struct{}{
	"transfer":           {},
	"credit_payment":     {},
	"debt_repayment":     {},
	"goal_deposit":       {},
	"goal_withdraw":      {},
	"goal_initial":       {},
	"balance_adjustment": {},
}

var entityTables = map[string]string{
	"account":             "accounts",
	"transaction":         "tx",
	"budget":              "budgets",
	"recurring_tx":        "recurring_tx",
	"favorite_tx":         "favorite_tx",
	"goal":                "goals",
	"debt":                "debts",
	"classification_rule": "user_classification_rules",
	"category":            "categories",
}

// PushRequest is the POST /sync/push body.
type PushRequest struct {
	DeviceID   *string         `json:"device_id"`
	Operations []PushOperation `json:"operations"`
}

// PushOperation is a single client operation.
type PushOperation struct {
	OperationID     string          `json:"operation_id"`
	Entity          string          `json:"entity"`
	Action          string          `json:"action"`
	BaseRevision    *int64          `json:"base_revision"`
	ClientUpdatedAt string          `json:"client_updated_at"`
	Data            json.RawMessage `json:"data"`
}

// OperationResult is the per-operation outcome.
type OperationResult struct {
	OperationID    string          `json:"operation_id"`
	Status         string          `json:"status"`
	ServerEntity   json.RawMessage `json:"server_entity"`
	Error          *string         `json:"error"`
	Message        *string         `json:"message"`
	ServerRevision *int64          `json:"server_revision"`
}

// PushResult is the POST /sync/push response body.
type PushResult struct {
	Results    []OperationResult `json:"results"`
	ServerTime time.Time         `json:"server_time"`
}

type storedSyncOperation struct {
	Entity   string
	Status   string
	EntityID string
}

// Push applies a batch of client operations, each in its own transaction.
func (s *Service) Push(ctx context.Context, userID, deviceID string, operations []PushOperation) (PushResult, error) {
	if !isUUID(userID) || !isUUID(deviceID) {
		return PushResult{}, fmt.Errorf("%w: invalid user or device id", ErrValidation)
	}

	results := make([]OperationResult, 0, len(operations))
	for _, operation := range operations {
		result, err := s.applyOperation(ctx, userID, deviceID, operation)
		if err != nil {
			return PushResult{}, err
		}
		results = append(results, result)
	}

	return PushResult{Results: results, ServerTime: time.Now().UTC()}, nil
}

func (s *Service) applyOperation(ctx context.Context, userID, deviceID string, op PushOperation) (OperationResult, error) {
	operationID := strings.TrimSpace(op.OperationID)
	if !isUUID(operationID) {
		return rejected(operationID, "invalid_request", "operation_id must be a UUID"), nil
	}

	entity := normalizeEntity(op.Entity)
	if entity == "" {
		return rejected(operationID, "unknown_entity", "unknown entity"), nil
	}

	fields, err := decodeFields(op.Data)
	if err != nil {
		return rejected(operationID, "invalid_request", "data must be a JSON object"), nil
	}

	if _, composite := compositeEntities[entity]; composite {
		return s.applyComposite(ctx, userID, deviceID, op, operationID, entity, fields)
	}

	if _, supported := entityTables[entity]; !supported {
		return rejected(operationID, "unknown_entity", "unknown entity"), nil
	}

	action := normalizeAction(op.Action)
	if action == "" {
		return rejected(operationID, "invalid_request", "action must be create, update, or delete"), nil
	}

	clientUpdatedAt, err := time.Parse(time.RFC3339, strings.TrimSpace(op.ClientUpdatedAt))
	if err != nil {
		return rejected(operationID, "invalid_request", "client_updated_at must be RFC3339"), nil
	}
	clientUpdatedAt = clientUpdatedAt.UTC()

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return OperationResult{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	stored, found, err := findSyncOperation(ctx, tx, operationID)
	if err != nil {
		return OperationResult{}, err
	}
	if found {
		entityRaw, revision, exists, err := fetchEntity(ctx, tx, stored.Entity, userID, stored.EntityID)
		if err != nil {
			return OperationResult{}, err
		}
		result := OperationResult{OperationID: operationID, Status: statusAlreadyApplied}
		if exists {
			result.ServerEntity = entityRaw
			result.ServerRevision = &revision
		}
		return result, nil
	}

	result, entityID, applied, err := s.dispatch(ctx, tx, userID, op, entity, action, fields)
	if err != nil {
		return OperationResult{}, err
	}

	if applied {
		if err := recordSyncOperation(ctx, tx, deviceID, operationID, entity, action, entityID); err != nil {
			return OperationResult{}, err
		}
		if clientUpdatedAt.Before(time.Now().UTC().Add(-staleUpdateWindow)) {
			if _, err := tx.Exec(ctx, `
				INSERT INTO audit_log (event, details)
				VALUES ('stale_client_update', jsonb_build_object(
					'operation_id', $1::text,
					'device_id', $2::text,
					'entity', $3::text,
					'action', $4::text
				))
			`, operationID, deviceID, entity, action); err != nil {
				return OperationResult{}, err
			}
		}
	}

	if err := tx.Commit(ctx); err != nil {
		return OperationResult{}, err
	}
	return result, nil
}

func (s *Service) applyComposite(ctx context.Context, userID, deviceID string, op PushOperation, operationID, entity string, fields map[string]json.RawMessage) (OperationResult, error) {
	if normalizeAction(op.Action) != "create" {
		return rejected(operationID, "invalid_action", "composite operations only support create"), nil
	}
	if op.BaseRevision != nil {
		return rejected(operationID, "base_revision_not_allowed", "base_revision is not allowed for composite operations"), nil
	}

	var dataOperationID string
	if raw, ok := fields["operation_id"]; ok {
		_ = json.Unmarshal(raw, &dataOperationID)
		dataOperationID = strings.TrimSpace(dataOperationID)
	}
	if !isUUID(dataOperationID) {
		return rejected(operationID, "invalid_request", "data.operation_id must be a UUID"), nil
	}
	if !strings.EqualFold(dataOperationID, operationID) {
		return rejected(operationID, "operation_id_mismatch", "data.operation_id must match operation_id"), nil
	}

	stored, found, err := s.findStoredOperation(ctx, operationID)
	if err != nil {
		return OperationResult{}, err
	}
	if found {
		// Composite results are not stored as a single entity; the service-level
		// operation_id remains the source of truth for already applied operations.
		_ = stored
		return OperationResult{OperationID: operationID, Status: statusAlreadyApplied}, nil
	}

	entityRaw, err := s.applyCompositeEntity(ctx, userID, entity, fields)
	if err != nil {
		if result, ok := compositeRejection(operationID, err); ok {
			return result, nil
		}
		return OperationResult{}, err
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return OperationResult{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()
	if err := recordSyncOperation(ctx, tx, deviceID, operationID, entity, "create", ""); err != nil {
		return OperationResult{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return OperationResult{}, err
	}

	return OperationResult{
		OperationID:  operationID,
		Status:       statusApplied,
		ServerEntity: entityRaw,
	}, nil
}

type transferCommand struct {
	FromAccountID string  `json:"from_account_id"`
	ToAccountID   string  `json:"to_account_id"`
	AmountMinor   int64   `json:"amount_minor"`
	OccurredOn    string  `json:"occurred_on"`
	Note          *string `json:"note"`
	OperationID   string  `json:"operation_id"`
	OpGroupID     *string `json:"op_group_id"`
}

type creditPaymentCommand struct {
	FromAccountID   string  `json:"from_account_id"`
	CreditAccountID string  `json:"credit_account_id"`
	AmountMinor     int64   `json:"amount_minor"`
	OccurredOn      string  `json:"occurred_on"`
	Note            *string `json:"note"`
	OperationID     string  `json:"operation_id"`
	OpGroupID       *string `json:"op_group_id"`
}

type debtRepaymentCommand struct {
	DebtID      string  `json:"debt_id"`
	AccountID   string  `json:"account_id"`
	AmountMinor int64   `json:"amount_minor"`
	OccurredOn  string  `json:"occurred_on"`
	Note        *string `json:"note"`
	OperationID string  `json:"operation_id"`
}

type goalTransferCommand struct {
	GoalID        string  `json:"goal_id"`
	AccountID     string  `json:"account_id"`
	FromAccountID string  `json:"from_account_id"`
	AmountMinor   int64   `json:"amount_minor"`
	OccurredOn    string  `json:"occurred_on"`
	Note          *string `json:"note"`
	OperationID   string  `json:"operation_id"`
}

type adjustmentCommand struct {
	AccountID   string `json:"account_id"`
	AmountMinor int64  `json:"amount_minor"`
	Reason      string `json:"reason"`
	OperationID string `json:"operation_id"`
}

type adjustmentResult struct {
	Adjustment accounts.Adjustment `json:"adjustment"`
	Account    accounts.Account    `json:"account"`
}

func (s *Service) applyCompositeEntity(ctx context.Context, userID, entity string, fields map[string]json.RawMessage) (json.RawMessage, error) {
	switch entity {
	case "transfer":
		var data transferCommand
		if err := decodeInto(fields, &data); err != nil {
			return nil, fmt.Errorf("%w: invalid transfer data", ErrValidation)
		}
		result, _, err := transfers.NewService(s.pool).Transfer(ctx, userID, transfers.TransferInput{
			FromAccountID: data.FromAccountID,
			ToAccountID:   data.ToAccountID,
			AmountMinor:   data.AmountMinor,
			OccurredOn:    data.OccurredOn,
			Note:          data.Note,
			OperationID:   data.OperationID,
			OpGroupID:     data.OpGroupID,
		})
		if err != nil {
			return nil, err
		}
		return marshalComposite(result)

	case "credit_payment":
		var data creditPaymentCommand
		if err := decodeInto(fields, &data); err != nil {
			return nil, fmt.Errorf("%w: invalid credit payment data", ErrValidation)
		}
		result, _, err := transfers.NewService(s.pool).CreditCardRepayment(ctx, userID, transfers.CreditCardRepaymentInput{
			FromAccountID:   data.FromAccountID,
			CreditAccountID: data.CreditAccountID,
			AmountMinor:     data.AmountMinor,
			OccurredOn:      data.OccurredOn,
			Note:            data.Note,
			OperationID:     data.OperationID,
			OpGroupID:       data.OpGroupID,
		})
		if err != nil {
			return nil, err
		}
		return marshalComposite(result)

	case "debt_repayment":
		var data debtRepaymentCommand
		if err := decodeInto(fields, &data); err != nil {
			return nil, fmt.Errorf("%w: invalid debt repayment data", ErrValidation)
		}
		result, _, err := debts.NewService(s.pool).CreateRepayment(ctx, userID, data.DebtID, debts.RepaymentInput{
			AccountID:   data.AccountID,
			AmountMinor: data.AmountMinor,
			OccurredOn:  data.OccurredOn,
			Note:        data.Note,
			OperationID: data.OperationID,
		})
		if err != nil {
			return nil, err
		}
		return marshalComposite(result)

	case "goal_initial":
		var data goalTransferCommand
		if err := decodeInto(fields, &data); err != nil {
			return nil, fmt.Errorf("%w: invalid goal initial data", ErrValidation)
		}
		result, err := goals.NewService(s.pool).CreateInitial(ctx, userID, data.GoalID, data.FromAccountID, data.AmountMinor, data.OccurredOn, data.OperationID)
		if err != nil {
			return nil, err
		}
		return marshalComposite(result)

	case "goal_deposit":
		var data goalTransferCommand
		if err := decodeInto(fields, &data); err != nil {
			return nil, fmt.Errorf("%w: invalid goal deposit data", ErrValidation)
		}
		result, err := goals.NewService(s.pool).Deposit(ctx, userID, data.GoalID, goals.TransferInput{
			AccountID:   data.AccountID,
			AmountMinor: data.AmountMinor,
			OccurredOn:  data.OccurredOn,
			Note:        data.Note,
			OperationID: data.OperationID,
		})
		if err != nil {
			return nil, err
		}
		return marshalComposite(result)

	case "goal_withdraw":
		var data goalTransferCommand
		if err := decodeInto(fields, &data); err != nil {
			return nil, fmt.Errorf("%w: invalid goal withdraw data", ErrValidation)
		}
		result, err := goals.NewService(s.pool).Withdraw(ctx, userID, data.GoalID, goals.TransferInput{
			AccountID:   data.AccountID,
			AmountMinor: data.AmountMinor,
			OccurredOn:  data.OccurredOn,
			Note:        data.Note,
			OperationID: data.OperationID,
		})
		if err != nil {
			return nil, err
		}
		return marshalComposite(result)

	case "balance_adjustment":
		var data adjustmentCommand
		if err := decodeInto(fields, &data); err != nil {
			return nil, fmt.Errorf("%w: invalid balance adjustment data", ErrValidation)
		}
		adjustmentService := accounts.NewService(s.pool)
		adjustment, _, err := adjustmentService.CreateAdjustment(ctx, userID, data.AccountID, accounts.AdjustmentInput{
			AmountMinor: data.AmountMinor,
			Reason:      data.Reason,
			OperationID: data.OperationID,
		})
		if err != nil {
			return nil, err
		}
		account, err := adjustmentService.Get(ctx, userID, data.AccountID)
		if err != nil {
			return nil, err
		}
		return marshalComposite(adjustmentResult{Adjustment: adjustment, Account: account})
	}

	return nil, fmt.Errorf("%w: unknown entity", ErrValidation)
}

func marshalComposite(value any) (json.RawMessage, error) {
	raw, err := json.Marshal(value)
	if err != nil {
		return nil, err
	}
	return json.RawMessage(raw), nil
}

func compositeRejection(operationID string, err error) (OperationResult, bool) {
	code := ""
	switch {
	case errors.Is(err, transfers.ErrSameAccount):
		code = "same_account"
	case errors.Is(err, transfers.ErrTransferFromCreditCard):
		code = "transfer_from_credit_card"
	case errors.Is(err, transfers.ErrUseCreditCardRepaymentEndpoint):
		code = "use_credit_card_repayment_endpoint"
	case errors.Is(err, transfers.ErrOverpayment), errors.Is(err, debts.ErrOverpayment):
		code = "overpayment"
	case errors.Is(err, transfers.ErrInsufficientFunds), errors.Is(err, goals.ErrInsufficientFunds):
		code = "insufficient_funds"
	case errors.Is(err, goals.ErrInsufficientSaved):
		code = "insufficient_savings"
	case errors.Is(err, goals.ErrInitialExists):
		code = "goal_initial_exists"
	case errors.Is(err, goals.ErrGoalHasSavings):
		code = "goal_has_savings"
	case errors.Is(err, debts.ErrHasRepayments):
		code = "has_repayments"
	case errors.Is(err, transfers.ErrInvalidCreditAccount):
		code = "invalid_credit_account"
	case errors.Is(err, transfers.ErrAccountNotFound),
		errors.Is(err, debts.ErrAccountNotFound),
		errors.Is(err, goals.ErrAccountNotFound),
		errors.Is(err, accounts.ErrNotFound):
		code = "account_not_found"
	case errors.Is(err, transfers.ErrOperationConflict),
		errors.Is(err, debts.ErrOperationConflict),
		errors.Is(err, goals.ErrOperationConflict),
		errors.Is(err, accounts.ErrOperationConflict):
		code = "operation_conflict"
	case errors.Is(err, debts.ErrNotFound), errors.Is(err, goals.ErrNotFound):
		code = "not_found"
	case errors.Is(err, transfers.ErrValidation),
		errors.Is(err, debts.ErrValidation),
		errors.Is(err, goals.ErrValidation),
		errors.Is(err, accounts.ErrValidation),
		errors.Is(err, ErrValidation):
		code = "validation_error"
	case errors.Is(err, accounts.ErrLastAccount):
		code = "last_account"
	default:
		return OperationResult{}, false
	}
	return rejected(operationID, code, err.Error()), true
}

func (s *Service) findStoredOperation(ctx context.Context, operationID string) (storedSyncOperation, bool, error) {
	var stored storedSyncOperation
	err := s.pool.QueryRow(ctx, `
		SELECT entity, status, COALESCE(server_entity_id::text, '')
		FROM sync_operations
		WHERE operation_id = $1::uuid
	`, operationID).Scan(&stored.Entity, &stored.Status, &stored.EntityID)
	if errors.Is(err, pgx.ErrNoRows) {
		return storedSyncOperation{}, false, nil
	}
	if err != nil {
		return storedSyncOperation{}, false, err
	}
	return stored, true, nil
}

func (s *Service) dispatch(
	ctx context.Context,
	tx pgx.Tx,
	userID string,
	op PushOperation,
	entity, action string,
	fields map[string]json.RawMessage,
) (OperationResult, string, bool, error) {
	switch entity {
	case "account":
		return s.applyAccount(ctx, tx, userID, op, action, fields)
	case "transaction":
		return s.applyTransaction(ctx, tx, userID, op, action, fields)
	case "budget":
		return s.applyBudget(ctx, tx, userID, op, action, fields)
	case "recurring_tx":
		return s.applyRecurring(ctx, tx, userID, op, action, fields)
	case "favorite_tx":
		return s.applyFavorite(ctx, tx, userID, op, action, fields)
	case "goal":
		return s.applyGoal(ctx, tx, userID, op, action, fields)
	case "debt":
		return s.applyDebt(ctx, tx, userID, op, action, fields)
	case "classification_rule":
		return s.applyRule(ctx, tx, userID, op, action, fields)
	case "category":
		return s.applyCategory(ctx, tx, userID, op, action, fields)
	default:
		return rejected(op.OperationID, "invalid_request", "unsupported entity"), "", false, nil
	}
}

// ---------------------------------------------------------------------------
// Accounts
// ---------------------------------------------------------------------------

type accountData struct {
	ID               *string `json:"id"`
	Name             *string `json:"name"`
	Type             *string `json:"type"`
	Description      *string `json:"description"`
	Color            *string `json:"color"`
	SortOrder        *int32  `json:"sort_order"`
	CreditLimitMinor *int64  `json:"credit_limit_minor"`
}

func (s *Service) applyAccount(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data accountData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid account data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "name", "type", "description", "color", "sort_order", "credit_limit_minor") {
			return rejected(op.OperationID, "invalid_request", "unsupported account field"), "", false, nil
		}
		if data.Name == nil || strings.TrimSpace(*data.Name) == "" {
			return rejected(op.OperationID, "validation_error", "name is required"), "", false, nil
		}
		if data.Type == nil || !validAccountType(strings.TrimSpace(*data.Type)) {
			return rejected(op.OperationID, "validation_error", "invalid account type"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "accounts", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "account id already exists"), "", false, nil
			}
		}

		var newID string
		err := tx.QueryRow(ctx, `
			INSERT INTO accounts (id, user_id, name, type, description, color, sort_order, credit_limit_minor)
			VALUES (
				COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3, $4, $5, $6,
				COALESCE($7, 0), $8
			)
			RETURNING id::text
		`, data.ID, userID, strings.TrimSpace(*data.Name), strings.TrimSpace(*data.Type),
			emptyToNil(data.Description), emptyToNil(data.Color), data.SortOrder, data.CreditLimitMinor).Scan(&newID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "account", newID)

	case "update":
		if !onlyKeys(fields, "id", "name", "description", "color", "sort_order", "credit_limit_minor") {
			return rejected(op.OperationID, "invalid_request", "unsupported account field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at
			FROM accounts
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "account not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return rejected(op.OperationID, "not_found", "account is deleted"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision && !onlyKeys(fields, "id", "name", "description", "color") {
			return conflict(op.OperationID, "revision_conflict", "account revision mismatch"), "", false, nil
		}

		sets := make([]string, 0, 5)
		args := make([]any, 0, 7)
		index := 1
		if hasKey(fields, "name") {
			if data.Name == nil || strings.TrimSpace(*data.Name) == "" {
				return rejected(op.OperationID, "validation_error", "name cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("name = $%d", index))
			args = append(args, strings.TrimSpace(*data.Name))
			index++
		}
		if hasKey(fields, "description") {
			sets = append(sets, fmt.Sprintf("description = $%d", index))
			args = append(args, emptyToNil(data.Description))
			index++
		}
		if hasKey(fields, "color") {
			sets = append(sets, fmt.Sprintf("color = $%d", index))
			args = append(args, emptyToNil(data.Color))
			index++
		}
		if hasKey(fields, "sort_order") {
			sets = append(sets, fmt.Sprintf("sort_order = $%d", index))
			args = append(args, int32Value(data.SortOrder))
			index++
		}
		if hasKey(fields, "credit_limit_minor") {
			sets = append(sets, fmt.Sprintf("credit_limit_minor = $%d", index))
			args = append(args, data.CreditLimitMinor)
			index++
		}

		sets = append(sets, "updated_at = now()", "revision = revision + 1")
		args = append(args, *data.ID, userID)
		query := `UPDATE accounts SET ` + strings.Join(sets, ", ") + `
			WHERE id = $` + strconv.Itoa(index) + `::uuid AND user_id = $` + strconv.Itoa(index+1) + `::uuid`
		if _, err := tx.Exec(ctx, query, args...); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "account", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported account field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at
			FROM accounts
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "account not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return alreadyAppliedResult(ctx, tx, userID, op.OperationID, "account", *data.ID)
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "account revision mismatch"), "", false, nil
		}
		var activeCount int
		if err := tx.QueryRow(ctx, `
			SELECT COUNT(*) FROM accounts WHERE user_id = $1::uuid AND deleted_at IS NULL
		`, userID).Scan(&activeCount); err != nil {
			return OperationResult{}, "", false, err
		}
		if activeCount <= 1 {
			return rejected(op.OperationID, "last_account", "cannot delete the last active account"), "", false, nil
		}
		if _, err := tx.Exec(ctx, `
			UPDATE accounts
			SET deleted_at = now(), updated_at = now(), revision = revision + 1
			WHERE id = $1::uuid AND user_id = $2::uuid
		`, *data.ID, userID); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "account", *data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Transactions
// ---------------------------------------------------------------------------

type transactionData struct {
	ID           *string `json:"id"`
	Type         *string `json:"type"`
	AmountMinor  *int64  `json:"amount_minor"`
	AccountID    *string `json:"account_id"`
	Category     *string `json:"category"`
	Note         *string `json:"note"`
	OccurredOn   *string `json:"occurred_on"`
	SpendingType *string `json:"spending_type"`
	OperationID  *string `json:"operation_id"`
}

func (s *Service) applyTransaction(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data transactionData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid transaction data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "type", "amount_minor", "account_id", "category", "note", "occurred_on", "spending_type", "operation_id") {
			return rejected(op.OperationID, "invalid_request", "unsupported transaction field"), "", false, nil
		}
		transactionType := ""
		if data.Type != nil {
			transactionType = strings.ToLower(strings.TrimSpace(*data.Type))
		}
		if transactionType != "expense" && transactionType != "income" {
			return rejected(op.OperationID, "unsupported_type", "only expense and income are supported"), "", false, nil
		}
		if data.AmountMinor == nil || *data.AmountMinor <= 0 {
			return rejected(op.OperationID, "validation_error", "amount_minor must be positive"), "", false, nil
		}
		if data.AccountID == nil || !isUUID(*data.AccountID) {
			return rejected(op.OperationID, "invalid_request", "account_id must be a UUID"), "", false, nil
		}
		ok, err := accountOwned(ctx, tx, userID, *data.AccountID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if !ok {
			return rejected(op.OperationID, "account_not_found", "account not found"), "", false, nil
		}
		if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
			return rejected(op.OperationID, "validation_error", "category is required"), "", false, nil
		}
		if data.OccurredOn == nil {
			return rejected(op.OperationID, "validation_error", "occurred_on is required"), "", false, nil
		}
		occurredOn, ok := parseDateString(*data.OccurredOn)
		if !ok {
			return rejected(op.OperationID, "validation_error", "occurred_on must be YYYY-MM-DD"), "", false, nil
		}
		spendingType, ok := parseSpendingType(data.SpendingType)
		if !ok {
			return rejected(op.OperationID, "validation_error", "invalid spending_type"), "", false, nil
		}
		operationID := op.OperationID
		if data.OperationID != nil && strings.TrimSpace(*data.OperationID) != "" {
			operationID = strings.TrimSpace(*data.OperationID)
		}
		if !isUUID(operationID) {
			return rejected(op.OperationID, "invalid_request", "operation_id must be a UUID"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "tx", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "transaction id already exists"), "", false, nil
			}
		}
		var txExists bool
		if err := tx.QueryRow(ctx, `SELECT EXISTS(SELECT 1 FROM tx WHERE operation_id = $1::uuid)`, operationID).Scan(&txExists); err != nil {
			return OperationResult{}, "", false, err
		}
		if txExists {
			return conflict(op.OperationID, "operation_conflict", "transaction operation_id is already used"), "", false, nil
		}

		var newID string
		err = tx.QueryRow(ctx, `
			INSERT INTO tx (
				id, user_id, account_id, type, amount_minor, category, note,
				occurred_on, spending_type, operation_id
			)
			VALUES (
				COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3::uuid, $4, $5, $6, $7,
				$8::date, $9, $10::uuid
			)
			RETURNING id::text
		`, data.ID, userID, *data.AccountID, transactionType, *data.AmountMinor,
			strings.TrimSpace(*data.Category), emptyToNil(data.Note), occurredOn, spendingType, operationID).Scan(&newID)
		if isUniqueViolation(err) {
			return conflict(op.OperationID, "operation_conflict", "transaction operation_id is already used"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}

		delta := int64(-*data.AmountMinor)
		if transactionType == "income" {
			delta = *data.AmountMinor
		}
		if _, err := tx.Exec(ctx, `
			UPDATE accounts
			SET balance_minor = balance_minor + $1, revision = revision + 1, updated_at = now()
			WHERE id = $2::uuid AND user_id = $3::uuid
		`, delta, *data.AccountID, userID); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "transaction", newID)

	case "update":
		if !onlyKeys(fields, "id", "type", "amount_minor", "account_id", "category", "note", "occurred_on", "spending_type") {
			return rejected(op.OperationID, "invalid_request", "unsupported transaction field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}

		_, err := transactions.UpdateTx(ctx, tx, userID, *data.ID, transactions.UpdateInput{
			AmountMinor:  data.AmountMinor,
			Category:     data.Category,
			AccountID:    data.AccountID,
			OccurredOn:   data.OccurredOn,
			Type:         data.Type,
			Note:         data.Note,
			SpendingType: data.SpendingType,
			BaseRevision: op.BaseRevision,
		})
		if err != nil {
			switch {
			case errors.Is(err, transactions.ErrNotFound):
				return rejected(op.OperationID, "not_found", "transaction not found"), "", false, nil
			case errors.Is(err, transactions.ErrAccountNotFound):
				return rejected(op.OperationID, "account_not_found", "account not found"), "", false, nil
			case errors.Is(err, transactions.ErrUnsupportedType):
				return rejected(op.OperationID, "unsupported_type", "only expense and income can be updated"), "", false, nil
			case errors.Is(err, transactions.ErrValidation):
				return rejected(op.OperationID, "validation_error", "invalid transaction payload"), "", false, nil
			case errors.Is(err, transactions.ErrRevisionConflict):
				return conflict(op.OperationID, "revision_conflict", "transaction revision mismatch"), "", false, nil
			default:
				return OperationResult{}, "", false, err
			}
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "transaction", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported transaction field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
			txType    string
			amount    int64
			accountID string
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at, type, amount_minor, account_id::text
			FROM tx
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt, &txType, &amount, &accountID)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "transaction not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return alreadyAppliedResult(ctx, tx, userID, op.OperationID, "transaction", *data.ID)
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "transaction revision mismatch"), "", false, nil
		}
		if txType != "expense" && txType != "income" {
			return rejected(op.OperationID, "unsupported_type", "only expense and income can be deleted"), "", false, nil
		}
		delta := amount
		if txType == "income" {
			delta = -amount
		}
		if _, err := tx.Exec(ctx, `
			UPDATE accounts
			SET balance_minor = balance_minor + $1, revision = revision + 1, updated_at = now()
			WHERE id = $2::uuid AND user_id = $3::uuid
		`, delta, accountID, userID); err != nil {
			return OperationResult{}, "", false, err
		}
		if _, err := tx.Exec(ctx, `
			UPDATE tx SET deleted_at = now(), updated_at = now(), revision = revision + 1
			WHERE id = $1::uuid AND user_id = $2::uuid
		`, *data.ID, userID); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "transaction", *data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Budgets
// ---------------------------------------------------------------------------

type budgetData struct {
	ID                      *string `json:"id"`
	Category                *string `json:"category"`
	LimitMinor              *int64  `json:"limit_minor"`
	AccountID               *string `json:"account_id"`
	IsActive                *bool   `json:"is_active"`
	WarningThresholdPercent *int32  `json:"warning_threshold_percent"`
}

func (s *Service) applyBudget(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data budgetData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid budget data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "category", "limit_minor", "account_id", "is_active", "warning_threshold_percent") {
			return rejected(op.OperationID, "invalid_request", "unsupported budget field"), "", false, nil
		}
		if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
			return rejected(op.OperationID, "validation_error", "category is required"), "", false, nil
		}
		if data.LimitMinor == nil || *data.LimitMinor <= 0 {
			return rejected(op.OperationID, "validation_error", "limit_minor must be positive"), "", false, nil
		}
		threshold := int32(80)
		if data.WarningThresholdPercent != nil {
			threshold = *data.WarningThresholdPercent
		}
		if threshold < 1 || threshold > 100 {
			return rejected(op.OperationID, "validation_error", "warning_threshold_percent must be between 1 and 100"), "", false, nil
		}
		isActive := true
		if data.IsActive != nil {
			isActive = *data.IsActive
		}
		accountID, err := activeOptionalAccount(ctx, tx, userID, data.AccountID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if accountID == nil && data.AccountID != nil && !fieldIsEmpty(data.AccountID) {
			return rejected(op.OperationID, "account_not_found", "account not found"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "budgets", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "budget id already exists"), "", false, nil
			}
		}
		var newID string
		err = tx.QueryRow(ctx, `
			INSERT INTO budgets (id, user_id, category, limit_minor, account_id, is_active, warning_threshold_percent)
			VALUES (COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3, $4, $5::uuid, $6, $7)
			RETURNING id::text
		`, data.ID, userID, strings.TrimSpace(*data.Category), *data.LimitMinor, accountID, isActive, threshold).Scan(&newID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "budget", newID)

	case "update":
		if !onlyKeys(fields, "id", "category", "limit_minor", "account_id", "is_active", "warning_threshold_percent") {
			return rejected(op.OperationID, "invalid_request", "unsupported budget field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at FROM budgets
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "budget not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return rejected(op.OperationID, "not_found", "budget is deleted"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "budget revision mismatch"), "", false, nil
		}

		sets := make([]string, 0, 6)
		args := make([]any, 0, 8)
		index := 1
		if hasKey(fields, "category") {
			if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
				return rejected(op.OperationID, "validation_error", "category cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("category = $%d", index))
			args = append(args, strings.TrimSpace(*data.Category))
			index++
		}
		if hasKey(fields, "limit_minor") {
			if data.LimitMinor == nil || *data.LimitMinor <= 0 {
				return rejected(op.OperationID, "validation_error", "limit_minor must be positive"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("limit_minor = $%d", index))
			args = append(args, *data.LimitMinor)
			index++
		}
		if hasKey(fields, "account_id") {
			accountID, err := activeOptionalAccount(ctx, tx, userID, data.AccountID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if accountID == nil && data.AccountID != nil && !fieldIsEmpty(data.AccountID) {
				return rejected(op.OperationID, "account_not_found", "account not found"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("account_id = $%d::uuid", index))
			args = append(args, accountID)
			index++
		}
		if hasKey(fields, "is_active") {
			if data.IsActive == nil {
				return rejected(op.OperationID, "validation_error", "is_active cannot be null"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("is_active = $%d", index))
			args = append(args, *data.IsActive)
			index++
		}
		if hasKey(fields, "warning_threshold_percent") {
			if data.WarningThresholdPercent == nil || *data.WarningThresholdPercent < 1 || *data.WarningThresholdPercent > 100 {
				return rejected(op.OperationID, "validation_error", "warning_threshold_percent must be between 1 and 100"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("warning_threshold_percent = $%d", index))
			args = append(args, *data.WarningThresholdPercent)
			index++
		}

		sets = append(sets, "updated_at = now()", "revision = revision + 1")
		args = append(args, *data.ID, userID)
		query := `UPDATE budgets SET ` + strings.Join(sets, ", ") + `
			WHERE id = $` + strconv.Itoa(index) + `::uuid AND user_id = $` + strconv.Itoa(index+1) + `::uuid`
		if _, err := tx.Exec(ctx, query, args...); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "budget", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported budget field"), "", false, nil
		}
		return softDelete(ctx, tx, userID, op, "budget", "budgets", data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Recurring templates
// ---------------------------------------------------------------------------

type recurringData struct {
	ID           *string `json:"id"`
	Type         *string `json:"type"`
	AmountMinor  *int64  `json:"amount_minor"`
	Category     *string `json:"category"`
	AccountID    *string `json:"account_id"`
	Frequency    *string `json:"frequency"`
	StartOn      *string `json:"start_on"`
	EndOn        *string `json:"end_on"`
	IsActive     *bool   `json:"is_active"`
	Note         *string `json:"note"`
	SpendingType *string `json:"spending_type"`
}

func (s *Service) applyRecurring(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data recurringData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid recurring data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "type", "amount_minor", "category", "account_id", "frequency", "start_on", "end_on", "note", "spending_type") {
			return rejected(op.OperationID, "invalid_request", "unsupported recurring field"), "", false, nil
		}
		transactionType := ""
		if data.Type != nil {
			transactionType = strings.ToLower(strings.TrimSpace(*data.Type))
		}
		if transactionType != "expense" && transactionType != "income" {
			return rejected(op.OperationID, "validation_error", "type must be expense or income"), "", false, nil
		}
		if data.AmountMinor == nil || *data.AmountMinor <= 0 {
			return rejected(op.OperationID, "validation_error", "amount_minor must be positive"), "", false, nil
		}
		if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
			return rejected(op.OperationID, "validation_error", "category is required"), "", false, nil
		}
		if data.AccountID == nil || !isUUID(*data.AccountID) {
			return rejected(op.OperationID, "invalid_request", "account_id must be a UUID"), "", false, nil
		}
		ok, err := accountOwned(ctx, tx, userID, *data.AccountID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if !ok {
			return rejected(op.OperationID, "account_not_found", "account not found"), "", false, nil
		}
		frequency, ok := parseFrequency(data.Frequency)
		if !ok {
			return rejected(op.OperationID, "validation_error", "invalid frequency"), "", false, nil
		}
		if data.StartOn == nil {
			return rejected(op.OperationID, "validation_error", "start_on is required"), "", false, nil
		}
		startOn, ok := parseDateString(*data.StartOn)
		if !ok {
			return rejected(op.OperationID, "validation_error", "start_on must be YYYY-MM-DD"), "", false, nil
		}
		endOn, ok := optionalRecurringDate(data, "end_on")
		if !ok {
			return rejected(op.OperationID, "validation_error", "end_on must be YYYY-MM-DD"), "", false, nil
		}
		if endOn != nil && *endOn < startOn {
			return rejected(op.OperationID, "validation_error", "end_on must not be before start_on"), "", false, nil
		}
		spendingType, ok := parseSpendingType(data.SpendingType)
		if !ok {
			return rejected(op.OperationID, "validation_error", "invalid spending_type"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "recurring_tx", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "recurring id already exists"), "", false, nil
			}
		}
		var newID string
		err = tx.QueryRow(ctx, `
			INSERT INTO recurring_tx (
				id, user_id, type, amount_minor, category, account_id, frequency,
				start_on, end_on, next_run_on, is_active, note, spending_type
			)
			VALUES (
				COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3, $4, $5, $6::uuid, $7,
				$8::date, $9::date, $8::date, true, $10, $11
			)
			RETURNING id::text
		`, data.ID, userID, transactionType, *data.AmountMinor, strings.TrimSpace(*data.Category),
			*data.AccountID, frequency, startOn, endOn, emptyToNil(data.Note), spendingType).Scan(&newID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "recurring_tx", newID)

	case "update":
		if !onlyKeys(fields, "id", "amount_minor", "category", "account_id", "frequency", "start_on", "end_on", "is_active", "note", "spending_type") {
			return rejected(op.OperationID, "invalid_request", "unsupported recurring field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
			startOn   time.Time
			nextRunOn time.Time
			endOn     *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at, start_on, next_run_on, end_on
			FROM recurring_tx
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt, &startOn, &nextRunOn, &endOn)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "recurring not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return rejected(op.OperationID, "not_found", "recurring is deleted"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "recurring revision mismatch"), "", false, nil
		}

		effectiveStart := startOn.Format("2006-01-02")
		if hasKey(fields, "start_on") {
			if data.StartOn == nil {
				return rejected(op.OperationID, "validation_error", "start_on cannot be null"), "", false, nil
			}
			parsed, ok := parseDateString(*data.StartOn)
			if !ok {
				return rejected(op.OperationID, "validation_error", "start_on must be YYYY-MM-DD"), "", false, nil
			}
			effectiveStart = parsed
		}
		effectiveEnd := ""
		if endOn != nil {
			effectiveEnd = endOn.Format("2006-01-02")
		}
		if hasKey(fields, "end_on") {
			parsed, ok := optionalRecurringDate(data, "end_on")
			if !ok {
				return rejected(op.OperationID, "validation_error", "end_on must be YYYY-MM-DD"), "", false, nil
			}
			effectiveEnd = ""
			if parsed != nil {
				effectiveEnd = *parsed
			}
		}
		if effectiveEnd != "" && effectiveEnd < effectiveStart {
			return rejected(op.OperationID, "validation_error", "end_on must not be before start_on"), "", false, nil
		}

		sets := make([]string, 0, 9)
		args := make([]any, 0, 11)
		index := 1
		if hasKey(fields, "amount_minor") {
			if data.AmountMinor == nil || *data.AmountMinor <= 0 {
				return rejected(op.OperationID, "validation_error", "amount_minor must be positive"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("amount_minor = $%d", index))
			args = append(args, *data.AmountMinor)
			index++
		}
		if hasKey(fields, "category") {
			if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
				return rejected(op.OperationID, "validation_error", "category cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("category = $%d", index))
			args = append(args, strings.TrimSpace(*data.Category))
			index++
		}
		if hasKey(fields, "account_id") {
			if data.AccountID == nil || !isUUID(*data.AccountID) {
				return rejected(op.OperationID, "invalid_request", "account_id must be a UUID"), "", false, nil
			}
			ok, err := accountOwned(ctx, tx, userID, *data.AccountID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if !ok {
				return rejected(op.OperationID, "account_not_found", "account not found"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("account_id = $%d::uuid", index))
			args = append(args, *data.AccountID)
			index++
		}
		if hasKey(fields, "frequency") {
			value, ok := parseFrequency(data.Frequency)
			if !ok {
				return rejected(op.OperationID, "validation_error", "invalid frequency"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("frequency = $%d", index))
			args = append(args, value)
			index++
		}
		if hasKey(fields, "start_on") {
			sets = append(sets, fmt.Sprintf("start_on = $%d::date", index))
			args = append(args, effectiveStart)
			index++
		}
		if hasKey(fields, "end_on") {
			sets = append(sets, fmt.Sprintf("end_on = $%d::date", index))
			if effectiveEnd == "" {
				args = append(args, nil)
			} else {
				args = append(args, effectiveEnd)
			}
			index++
		}
		if hasKey(fields, "is_active") {
			if data.IsActive == nil {
				return rejected(op.OperationID, "validation_error", "is_active cannot be null"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("is_active = $%d", index))
			args = append(args, *data.IsActive)
			index++
		}
		if hasKey(fields, "note") {
			sets = append(sets, fmt.Sprintf("note = $%d", index))
			args = append(args, emptyToNil(data.Note))
			index++
		}
		if hasKey(fields, "spending_type") {
			value, ok := parseSpendingType(data.SpendingType)
			if !ok {
				return rejected(op.OperationID, "validation_error", "invalid spending_type"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("spending_type = $%d", index))
			args = append(args, value)
			index++
		}

		nextRun := nextRunOn.Format("2006-01-02")
		if (hasKey(fields, "frequency") || hasKey(fields, "start_on")) && nextRun < effectiveStart {
			sets = append(sets, fmt.Sprintf("next_run_on = $%d::date", index))
			args = append(args, effectiveStart)
			index++
		}
		sets = append(sets, "updated_at = now()", "revision = revision + 1")
		args = append(args, *data.ID, userID)
		query := `UPDATE recurring_tx SET ` + strings.Join(sets, ", ") + `
			WHERE id = $` + strconv.Itoa(index) + `::uuid AND user_id = $` + strconv.Itoa(index+1) + `::uuid`
		if _, err := tx.Exec(ctx, query, args...); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "recurring_tx", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported recurring field"), "", false, nil
		}
		return softDelete(ctx, tx, userID, op, "recurring_tx", "recurring_tx", data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Favorite templates
// ---------------------------------------------------------------------------

type favoriteData struct {
	ID           *string `json:"id"`
	Name         *string `json:"name"`
	Type         *string `json:"type"`
	AmountMinor  *int64  `json:"amount_minor"`
	Category     *string `json:"category"`
	AccountID    *string `json:"account_id"`
	Note         *string `json:"note"`
	SpendingType *string `json:"spending_type"`
}

func (s *Service) applyFavorite(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data favoriteData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid favorite data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "name", "type", "amount_minor", "category", "account_id", "note", "spending_type") {
			return rejected(op.OperationID, "invalid_request", "unsupported favorite field"), "", false, nil
		}
		if data.Name == nil || strings.TrimSpace(*data.Name) == "" {
			return rejected(op.OperationID, "validation_error", "name is required"), "", false, nil
		}
		transactionType := ""
		if data.Type != nil {
			transactionType = strings.ToLower(strings.TrimSpace(*data.Type))
		}
		if transactionType != "expense" && transactionType != "income" {
			return rejected(op.OperationID, "validation_error", "type must be expense or income"), "", false, nil
		}
		if data.AmountMinor == nil || *data.AmountMinor <= 0 {
			return rejected(op.OperationID, "validation_error", "amount_minor must be positive"), "", false, nil
		}
		if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
			return rejected(op.OperationID, "validation_error", "category is required"), "", false, nil
		}
		if data.AccountID == nil || !isUUID(*data.AccountID) {
			return rejected(op.OperationID, "invalid_request", "account_id must be a UUID"), "", false, nil
		}
		ok, err := accountOwned(ctx, tx, userID, *data.AccountID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if !ok {
			return rejected(op.OperationID, "account_not_found", "account not found"), "", false, nil
		}
		spendingType, ok := parseSpendingType(data.SpendingType)
		if !ok {
			return rejected(op.OperationID, "validation_error", "invalid spending_type"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "favorite_tx", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "favorite id already exists"), "", false, nil
			}
		}
		var newID string
		err = tx.QueryRow(ctx, `
			INSERT INTO favorite_tx (
				id, user_id, name, type, amount_minor, category, account_id, note, spending_type
			)
			VALUES (COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3, $4, $5, $6, $7::uuid, $8, $9)
			RETURNING id::text
		`, data.ID, userID, strings.TrimSpace(*data.Name), transactionType, *data.AmountMinor,
			strings.TrimSpace(*data.Category), *data.AccountID, emptyToNil(data.Note), spendingType).Scan(&newID)
		if isUniqueViolation(err) {
			return rejected(op.OperationID, "name_exists", "favorite name already exists"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "favorite_tx", newID)

	case "update":
		if !onlyKeys(fields, "id", "name", "type", "amount_minor", "category", "account_id", "note", "spending_type") {
			return rejected(op.OperationID, "invalid_request", "unsupported favorite field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at FROM favorite_tx
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "favorite not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return rejected(op.OperationID, "not_found", "favorite is deleted"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "favorite revision mismatch"), "", false, nil
		}

		sets := make([]string, 0, 7)
		args := make([]any, 0, 9)
		index := 1
		if hasKey(fields, "name") {
			if data.Name == nil || strings.TrimSpace(*data.Name) == "" {
				return rejected(op.OperationID, "validation_error", "name cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("name = $%d", index))
			args = append(args, strings.TrimSpace(*data.Name))
			index++
		}
		if hasKey(fields, "type") {
			transactionType := ""
			if data.Type != nil {
				transactionType = strings.ToLower(strings.TrimSpace(*data.Type))
			}
			if transactionType != "expense" && transactionType != "income" {
				return rejected(op.OperationID, "validation_error", "type must be expense or income"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("type = $%d", index))
			args = append(args, transactionType)
			index++
		}
		if hasKey(fields, "amount_minor") {
			if data.AmountMinor == nil || *data.AmountMinor <= 0 {
				return rejected(op.OperationID, "validation_error", "amount_minor must be positive"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("amount_minor = $%d", index))
			args = append(args, *data.AmountMinor)
			index++
		}
		if hasKey(fields, "category") {
			if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
				return rejected(op.OperationID, "validation_error", "category cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("category = $%d", index))
			args = append(args, strings.TrimSpace(*data.Category))
			index++
		}
		if hasKey(fields, "account_id") {
			if data.AccountID == nil || !isUUID(*data.AccountID) {
				return rejected(op.OperationID, "invalid_request", "account_id must be a UUID"), "", false, nil
			}
			ok, err := accountOwned(ctx, tx, userID, *data.AccountID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if !ok {
				return rejected(op.OperationID, "account_not_found", "account not found"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("account_id = $%d::uuid", index))
			args = append(args, *data.AccountID)
			index++
		}
		if hasKey(fields, "note") {
			sets = append(sets, fmt.Sprintf("note = $%d", index))
			args = append(args, emptyToNil(data.Note))
			index++
		}
		if hasKey(fields, "spending_type") {
			value, ok := parseSpendingType(data.SpendingType)
			if !ok {
				return rejected(op.OperationID, "validation_error", "invalid spending_type"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("spending_type = $%d", index))
			args = append(args, value)
			index++
		}

		sets = append(sets, "updated_at = now()", "revision = revision + 1")
		args = append(args, *data.ID, userID)
		query := `UPDATE favorite_tx SET ` + strings.Join(sets, ", ") + `
			WHERE id = $` + strconv.Itoa(index) + `::uuid AND user_id = $` + strconv.Itoa(index+1) + `::uuid`
		if _, err := tx.Exec(ctx, query, args...); err != nil {
			if isUniqueViolation(err) {
				return rejected(op.OperationID, "name_exists", "favorite name already exists"), "", false, nil
			}
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "favorite_tx", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported favorite field"), "", false, nil
		}
		return softDelete(ctx, tx, userID, op, "favorite_tx", "favorite_tx", data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Categories
// ---------------------------------------------------------------------------

type categoryData struct {
	ID        *string `json:"id"`
	Name      *string `json:"name"`
	Type      *string `json:"type"`
	Icon      *string `json:"icon"`
	Color     *string `json:"color"`
	SortOrder *int32  `json:"sort_order"`
}

func (s *Service) applyCategory(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data categoryData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid category data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "name", "type", "icon", "color", "sort_order") {
			return rejected(op.OperationID, "invalid_request", "unsupported category field"), "", false, nil
		}
		if data.Name == nil || strings.TrimSpace(*data.Name) == "" {
			return rejected(op.OperationID, "validation_error", "name is required"), "", false, nil
		}
		if utf8.RuneCountInString(strings.TrimSpace(*data.Name)) > 80 {
			return rejected(op.OperationID, "validation_error", "name is too long"), "", false, nil
		}
		if syncMetaTooLong(data.Icon, data.Color) {
			return rejected(op.OperationID, "validation_error", "icon or color is too long"), "", false, nil
		}
		categoryType := ""
		if data.Type != nil {
			categoryType = strings.ToLower(strings.TrimSpace(*data.Type))
		}
		if categoryType != "expense" && categoryType != "income" {
			return rejected(op.OperationID, "validation_error", "type must be expense or income"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "categories", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "category id already exists"), "", false, nil
			}
		}
		sortOrder := int32(0)
		if data.SortOrder != nil {
			sortOrder = *data.SortOrder
		}
		var newID string
		err := tx.QueryRow(ctx, `
			INSERT INTO categories (id, user_id, name, type, icon, color, sort_order)
			VALUES (COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3, $4, $5, $6, $7)
			RETURNING id::text
		`, data.ID, userID, strings.TrimSpace(*data.Name), categoryType,
			emptyToNil(data.Icon), emptyToNil(data.Color), sortOrder).Scan(&newID)
		if isUniqueViolation(err) {
			return rejected(op.OperationID, "name_exists", "category name already exists"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "category", newID)

	case "update":
		if !onlyKeys(fields, "id", "name", "icon", "color", "sort_order") {
			return rejected(op.OperationID, "invalid_request", "unsupported category field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at FROM categories
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "category not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return rejected(op.OperationID, "not_found", "category is deleted"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "category revision mismatch"), "", false, nil
		}

		sets := make([]string, 0, 4)
		args := make([]any, 0, 6)
		index := 1
		if hasKey(fields, "name") {
			if data.Name == nil || strings.TrimSpace(*data.Name) == "" {
				return rejected(op.OperationID, "validation_error", "name cannot be empty"), "", false, nil
			}
			if utf8.RuneCountInString(strings.TrimSpace(*data.Name)) > 80 {
				return rejected(op.OperationID, "validation_error", "name is too long"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("name = $%d", index))
			args = append(args, strings.TrimSpace(*data.Name))
			index++
		}
		if hasKey(fields, "icon") {
			if syncMetaTooLong(data.Icon, nil) {
				return rejected(op.OperationID, "validation_error", "icon is too long"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("icon = $%d", index))
			args = append(args, emptyToNil(data.Icon))
			index++
		}
		if hasKey(fields, "color") {
			if syncMetaTooLong(nil, data.Color) {
				return rejected(op.OperationID, "validation_error", "color is too long"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("color = $%d", index))
			args = append(args, emptyToNil(data.Color))
			index++
		}
		if hasKey(fields, "sort_order") {
			if data.SortOrder == nil {
				return rejected(op.OperationID, "validation_error", "sort_order cannot be null"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("sort_order = $%d", index))
			args = append(args, *data.SortOrder)
			index++
		}

		sets = append(sets, "updated_at = now()", "revision = revision + 1")
		args = append(args, *data.ID, userID)
		query := `UPDATE categories SET ` + strings.Join(sets, ", ") + `
			WHERE id = $` + strconv.Itoa(index) + `::uuid AND user_id = $` + strconv.Itoa(index+1) + `::uuid`
		_, err = tx.Exec(ctx, query, args...)
		if isUniqueViolation(err) {
			return rejected(op.OperationID, "name_exists", "category name already exists"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "category", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported category field"), "", false, nil
		}
		return softDelete(ctx, tx, userID, op, "category", "categories", data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Goals
// ---------------------------------------------------------------------------

type goalData struct {
	ID                *string `json:"id"`
	Name              *string `json:"name"`
	TargetAmountMinor *int64  `json:"target_amount_minor"`
	TargetOn          *string `json:"target_on"`
	Description       *string `json:"description"`
	Icon              *string `json:"icon"`
	Priority          *string `json:"priority"`
	IncludeInTotal    *bool   `json:"include_in_total"`
}

func (s *Service) applyGoal(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data goalData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid goal data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "name", "target_amount_minor", "target_on", "description", "icon", "priority", "include_in_total") {
			return rejected(op.OperationID, "invalid_request", "unsupported goal field"), "", false, nil
		}
		if data.Name == nil || strings.TrimSpace(*data.Name) == "" {
			return rejected(op.OperationID, "validation_error", "name is required"), "", false, nil
		}
		if data.TargetAmountMinor == nil || *data.TargetAmountMinor <= 0 {
			return rejected(op.OperationID, "validation_error", "target_amount_minor must be positive"), "", false, nil
		}
		priority := "medium"
		if data.Priority != nil {
			value := strings.ToLower(strings.TrimSpace(*data.Priority))
			if value != "low" && value != "medium" && value != "high" {
				return rejected(op.OperationID, "validation_error", "invalid priority"), "", false, nil
			}
			priority = value
		}
		includeInTotal := true
		if data.IncludeInTotal != nil {
			includeInTotal = *data.IncludeInTotal
		}
		targetOn, ok := optionalGoalDate(data, "target_on")
		if !ok {
			return rejected(op.OperationID, "validation_error", "target_on must be YYYY-MM-DD"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "goals", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "goal id already exists"), "", false, nil
			}
		}
		var newID string
		err := tx.QueryRow(ctx, `
			INSERT INTO goals (
				id, user_id, name, target_amount_minor, saved_amount_minor, target_on,
				description, icon, priority, status, include_in_total
			)
			VALUES (
				COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3, $4, 0, $5::date,
				$6, $7, $8, 'active', $9
			)
			RETURNING id::text
		`, data.ID, userID, strings.TrimSpace(*data.Name), *data.TargetAmountMinor, targetOn,
			emptyToNil(data.Description), emptyToNil(data.Icon), priority, includeInTotal).Scan(&newID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "goal", newID)

	case "update":
		if !onlyKeys(fields, "id", "name", "target_amount_minor", "target_on", "description", "icon", "priority", "include_in_total") {
			return rejected(op.OperationID, "invalid_request", "unsupported goal field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
			saved     int64
			target    int64
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at, saved_amount_minor, target_amount_minor
			FROM goals
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt, &saved, &target)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "goal not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return rejected(op.OperationID, "not_found", "goal is deleted"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision && !onlyKeys(fields, "id", "description") {
			return conflict(op.OperationID, "revision_conflict", "goal revision mismatch"), "", false, nil
		}

		sets := make([]string, 0, 8)
		args := make([]any, 0, 10)
		index := 1
		if hasKey(fields, "name") {
			if data.Name == nil || strings.TrimSpace(*data.Name) == "" {
				return rejected(op.OperationID, "validation_error", "name cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("name = $%d", index))
			args = append(args, strings.TrimSpace(*data.Name))
			index++
		}
		if hasKey(fields, "target_amount_minor") {
			if data.TargetAmountMinor == nil || *data.TargetAmountMinor <= 0 {
				return rejected(op.OperationID, "validation_error", "target_amount_minor must be positive"), "", false, nil
			}
			target = *data.TargetAmountMinor
			sets = append(sets, fmt.Sprintf("target_amount_minor = $%d", index))
			args = append(args, target)
			index++
		}
		if hasKey(fields, "target_on") {
			value, ok := optionalGoalDate(data, "target_on")
			if !ok {
				return rejected(op.OperationID, "validation_error", "target_on must be YYYY-MM-DD"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("target_on = $%d::date", index))
			if value == nil {
				args = append(args, nil)
			} else {
				args = append(args, *value)
			}
			index++
		}
		if hasKey(fields, "description") {
			sets = append(sets, fmt.Sprintf("description = $%d", index))
			args = append(args, emptyToNil(data.Description))
			index++
		}
		if hasKey(fields, "icon") {
			sets = append(sets, fmt.Sprintf("icon = $%d", index))
			args = append(args, emptyToNil(data.Icon))
			index++
		}
		if hasKey(fields, "priority") {
			value := ""
			if data.Priority != nil {
				value = strings.ToLower(strings.TrimSpace(*data.Priority))
			}
			if value != "low" && value != "medium" && value != "high" {
				return rejected(op.OperationID, "validation_error", "invalid priority"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("priority = $%d", index))
			args = append(args, value)
			index++
		}
		if hasKey(fields, "include_in_total") {
			if data.IncludeInTotal == nil {
				return rejected(op.OperationID, "validation_error", "include_in_total cannot be null"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("include_in_total = $%d", index))
			args = append(args, *data.IncludeInTotal)
			index++
		}
		status := "active"
		if saved >= target {
			status = "completed"
		}
		sets = append(sets, fmt.Sprintf("status = $%d", index))
		args = append(args, status)
		index++
		sets = append(sets, "updated_at = now()", "revision = revision + 1")
		args = append(args, *data.ID, userID)
		query := `UPDATE goals SET ` + strings.Join(sets, ", ") + `
			WHERE id = $` + strconv.Itoa(index) + `::uuid AND user_id = $` + strconv.Itoa(index+1) + `::uuid`
		if _, err := tx.Exec(ctx, query, args...); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "goal", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported goal field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
			saved     int64
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at, saved_amount_minor FROM goals
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt, &saved)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "goal not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return alreadyAppliedResult(ctx, tx, userID, op.OperationID, "goal", *data.ID)
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "goal revision mismatch"), "", false, nil
		}
		if saved > 0 {
			return rejected(op.OperationID, "goal_has_savings", "withdraw all savings before deleting the goal"), "", false, nil
		}
		if _, err := tx.Exec(ctx, `
			UPDATE goals SET deleted_at = now(), updated_at = now(), revision = revision + 1
			WHERE id = $1::uuid AND user_id = $2::uuid
		`, *data.ID, userID); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "goal", *data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Debts
// ---------------------------------------------------------------------------

type debtData struct {
	ID                  *string `json:"id"`
	Counterparty        *string `json:"counterparty"`
	Direction           *string `json:"direction"`
	OriginalAmountMinor *int64  `json:"original_amount_minor"`
	Description         *string `json:"description"`
	DueOn               *string `json:"due_on"`
}

func (s *Service) applyDebt(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data debtData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid debt data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "counterparty", "direction", "original_amount_minor", "description", "due_on") {
			return rejected(op.OperationID, "invalid_request", "unsupported debt field"), "", false, nil
		}
		if data.Counterparty == nil || strings.TrimSpace(*data.Counterparty) == "" {
			return rejected(op.OperationID, "validation_error", "counterparty is required"), "", false, nil
		}
		direction := ""
		if data.Direction != nil {
			direction = strings.ToLower(strings.TrimSpace(*data.Direction))
		}
		if direction != "i_owe" && direction != "owed_to_me" {
			return rejected(op.OperationID, "validation_error", "direction must be i_owe or owed_to_me"), "", false, nil
		}
		if data.OriginalAmountMinor == nil || *data.OriginalAmountMinor <= 0 {
			return rejected(op.OperationID, "validation_error", "original_amount_minor must be positive"), "", false, nil
		}
		dueOn, ok := optionalDebtDate(data, "due_on")
		if !ok {
			return rejected(op.OperationID, "validation_error", "due_on must be YYYY-MM-DD"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "debts", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "debt id already exists"), "", false, nil
			}
		}
		var newID string
		err := tx.QueryRow(ctx, `
			INSERT INTO debts (
				id, user_id, counterparty, direction, original_amount_minor,
				remaining_amount_minor, description, due_on
			)
			VALUES (
				COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3, $4, $5, $5, $6, $7::date
			)
			RETURNING id::text
		`, data.ID, userID, strings.TrimSpace(*data.Counterparty), direction, *data.OriginalAmountMinor,
			emptyToNil(data.Description), dueOn).Scan(&newID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "debt", newID)

	case "update":
		if !onlyKeys(fields, "id", "counterparty", "description", "due_on") {
			return rejected(op.OperationID, "invalid_request", "unsupported debt field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at FROM debts
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "debt not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return rejected(op.OperationID, "not_found", "debt is deleted"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision && !onlyKeys(fields, "id", "description") {
			return conflict(op.OperationID, "revision_conflict", "debt revision mismatch"), "", false, nil
		}

		sets := make([]string, 0, 3)
		args := make([]any, 0, 5)
		index := 1
		if hasKey(fields, "counterparty") {
			if data.Counterparty == nil || strings.TrimSpace(*data.Counterparty) == "" {
				return rejected(op.OperationID, "validation_error", "counterparty cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("counterparty = $%d", index))
			args = append(args, strings.TrimSpace(*data.Counterparty))
			index++
		}
		if hasKey(fields, "description") {
			sets = append(sets, fmt.Sprintf("description = $%d", index))
			args = append(args, emptyToNil(data.Description))
			index++
		}
		if hasKey(fields, "due_on") {
			value, ok := optionalDebtDate(data, "due_on")
			if !ok {
				return rejected(op.OperationID, "validation_error", "due_on must be YYYY-MM-DD"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("due_on = $%d::date", index))
			if value == nil {
				args = append(args, nil)
			} else {
				args = append(args, *value)
			}
			index++
		}

		sets = append(sets, "updated_at = now()", "revision = revision + 1")
		args = append(args, *data.ID, userID)
		query := `UPDATE debts SET ` + strings.Join(sets, ", ") + `
			WHERE id = $` + strconv.Itoa(index) + `::uuid AND user_id = $` + strconv.Itoa(index+1) + `::uuid`
		if _, err := tx.Exec(ctx, query, args...); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "debt", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported debt field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at FROM debts
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "debt not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return alreadyAppliedResult(ctx, tx, userID, op.OperationID, "debt", *data.ID)
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "debt revision mismatch"), "", false, nil
		}
		var repayments int
		if err := tx.QueryRow(ctx, `
			SELECT COUNT(*) FROM debt_repayments WHERE debt_id = $1::uuid
		`, *data.ID).Scan(&repayments); err != nil {
			return OperationResult{}, "", false, err
		}
		if repayments > 0 {
			return rejected(op.OperationID, "has_repayments", "cannot delete a debt with repayments"), "", false, nil
		}
		if _, err := tx.Exec(ctx, `
			UPDATE debts SET deleted_at = now(), updated_at = now(), revision = revision + 1
			WHERE id = $1::uuid AND user_id = $2::uuid
		`, *data.ID, userID); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "debt", *data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Classification rules
// ---------------------------------------------------------------------------

type ruleData struct {
	ID           *string `json:"id"`
	Pattern      *string `json:"pattern"`
	Category     *string `json:"category"`
	SpendingType *string `json:"spending_type"`
}

func (s *Service) applyRule(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, action string, fields map[string]json.RawMessage) (OperationResult, string, bool, error) {
	var data ruleData
	if err := decodeInto(fields, &data); err != nil {
		return rejected(op.OperationID, "invalid_request", "invalid classification rule data"), "", false, nil
	}

	switch action {
	case "create":
		if !onlyKeys(fields, "id", "pattern", "category", "spending_type") {
			return rejected(op.OperationID, "invalid_request", "unsupported classification rule field"), "", false, nil
		}
		if data.Pattern == nil || strings.TrimSpace(*data.Pattern) == "" {
			return rejected(op.OperationID, "validation_error", "pattern is required"), "", false, nil
		}
		if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
			return rejected(op.OperationID, "validation_error", "category is required"), "", false, nil
		}
		spendingType, ok := parseRequiredSpendingType(data.SpendingType)
		if !ok {
			return rejected(op.OperationID, "validation_error", "invalid spending_type"), "", false, nil
		}
		if data.ID != nil {
			if !isUUID(*data.ID) {
				return rejected(op.OperationID, "invalid_request", "id must be a UUID"), "", false, nil
			}
			exists, err := idExists(ctx, tx, "user_classification_rules", *data.ID)
			if err != nil {
				return OperationResult{}, "", false, err
			}
			if exists {
				return conflict(op.OperationID, "already_exists", "classification rule id already exists"), "", false, nil
			}
		}
		var newID string
		err := tx.QueryRow(ctx, `
			INSERT INTO user_classification_rules (id, user_id, pattern, category, spending_type)
			VALUES (COALESCE($1::uuid, gen_random_uuid()), $2::uuid, $3, $4, $5)
			RETURNING id::text
		`, data.ID, userID, strings.TrimSpace(*data.Pattern), strings.TrimSpace(*data.Category), spendingType).Scan(&newID)
		if err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "classification_rule", newID)

	case "update":
		if !onlyKeys(fields, "id", "pattern", "category", "spending_type") {
			return rejected(op.OperationID, "invalid_request", "unsupported classification rule field"), "", false, nil
		}
		if data.ID == nil || !isUUID(*data.ID) {
			return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
		}
		var (
			revision  int64
			deletedAt *time.Time
		)
		err := tx.QueryRow(ctx, `
			SELECT revision, deleted_at FROM user_classification_rules
			WHERE id = $1::uuid AND user_id = $2::uuid
			FOR UPDATE
		`, *data.ID, userID).Scan(&revision, &deletedAt)
		if errors.Is(err, pgx.ErrNoRows) {
			return rejected(op.OperationID, "not_found", "classification rule not found"), "", false, nil
		}
		if err != nil {
			return OperationResult{}, "", false, err
		}
		if deletedAt != nil {
			return rejected(op.OperationID, "not_found", "classification rule is deleted"), "", false, nil
		}
		if op.BaseRevision == nil {
			return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
		}
		if revision != *op.BaseRevision {
			return conflict(op.OperationID, "revision_conflict", "classification rule revision mismatch"), "", false, nil
		}

		sets := make([]string, 0, 3)
		args := make([]any, 0, 5)
		index := 1
		if hasKey(fields, "pattern") {
			if data.Pattern == nil || strings.TrimSpace(*data.Pattern) == "" {
				return rejected(op.OperationID, "validation_error", "pattern cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("pattern = $%d", index))
			args = append(args, strings.TrimSpace(*data.Pattern))
			index++
		}
		if hasKey(fields, "category") {
			if data.Category == nil || strings.TrimSpace(*data.Category) == "" {
				return rejected(op.OperationID, "validation_error", "category cannot be empty"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("category = $%d", index))
			args = append(args, strings.TrimSpace(*data.Category))
			index++
		}
		if hasKey(fields, "spending_type") {
			value, ok := parseRequiredSpendingType(data.SpendingType)
			if !ok {
				return rejected(op.OperationID, "validation_error", "invalid spending_type"), "", false, nil
			}
			sets = append(sets, fmt.Sprintf("spending_type = $%d", index))
			args = append(args, value)
			index++
		}

		sets = append(sets, "updated_at = now()", "revision = revision + 1")
		args = append(args, *data.ID, userID)
		query := `UPDATE user_classification_rules SET ` + strings.Join(sets, ", ") + `
			WHERE id = $` + strconv.Itoa(index) + `::uuid AND user_id = $` + strconv.Itoa(index+1) + `::uuid`
		if _, err := tx.Exec(ctx, query, args...); err != nil {
			return OperationResult{}, "", false, err
		}
		return appliedResult(ctx, tx, userID, op.OperationID, "classification_rule", *data.ID)

	case "delete":
		if !onlyKeys(fields, "id") {
			return rejected(op.OperationID, "invalid_request", "unsupported classification rule field"), "", false, nil
		}
		return softDelete(ctx, tx, userID, op, "classification_rule", "user_classification_rules", data.ID)
	}

	return rejected(op.OperationID, "invalid_request", "unsupported action"), "", false, nil
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

// softDelete applies the common revision-checked soft delete.
func softDelete(ctx context.Context, tx pgx.Tx, userID string, op PushOperation, entity, table string, id *string) (OperationResult, string, bool, error) {
	if id == nil || !isUUID(*id) {
		return rejected(op.OperationID, "invalid_request", "id is required"), "", false, nil
	}
	var (
		revision  int64
		deletedAt *time.Time
	)
	err := tx.QueryRow(ctx, `
		SELECT revision, deleted_at FROM `+table+`
		WHERE id = $1::uuid AND user_id = $2::uuid
		FOR UPDATE
	`, *id, userID).Scan(&revision, &deletedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return rejected(op.OperationID, "not_found", entity+" not found"), "", false, nil
	}
	if err != nil {
		return OperationResult{}, "", false, err
	}
	if deletedAt != nil {
		return alreadyAppliedResult(ctx, tx, userID, op.OperationID, entity, *id)
	}
	if op.BaseRevision == nil {
		return rejected(op.OperationID, "invalid_request", "base_revision is required"), "", false, nil
	}
	if revision != *op.BaseRevision {
		return conflict(op.OperationID, "revision_conflict", entity+" revision mismatch"), "", false, nil
	}
	if _, err := tx.Exec(ctx, `
		UPDATE `+table+`
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid
	`, *id, userID); err != nil {
		return OperationResult{}, "", false, err
	}
	return appliedResult(ctx, tx, userID, op.OperationID, entity, *id)
}

func findSyncOperation(ctx context.Context, tx pgx.Tx, operationID string) (storedSyncOperation, bool, error) {
	var stored storedSyncOperation
	err := tx.QueryRow(ctx, `
		SELECT entity, status, COALESCE(server_entity_id::text, '')
		FROM sync_operations
		WHERE operation_id = $1::uuid
	`, operationID).Scan(&stored.Entity, &stored.Status, &stored.EntityID)
	if errors.Is(err, pgx.ErrNoRows) {
		return storedSyncOperation{}, false, nil
	}
	if err != nil {
		return storedSyncOperation{}, false, err
	}
	return stored, true, nil
}

func recordSyncOperation(ctx context.Context, tx pgx.Tx, deviceID, operationID, entity, action, entityID string) error {
	_, err := tx.Exec(ctx, `
		INSERT INTO sync_operations (device_id, operation_id, entity, action, status, server_entity_id)
		VALUES ($1::uuid, $2::uuid, $3, $4, 'applied', NULLIF($5, '')::uuid)
	`, deviceID, operationID, entity, action, entityID)
	return err
}

func fetchEntity(ctx context.Context, tx pgx.Tx, entity, userID, id string) (json.RawMessage, int64, bool, error) {
	table, ok := entityTables[entity]
	if !ok || !isUUID(id) {
		return nil, 0, false, nil
	}
	var (
		raw      []byte
		revision int64
	)
	err := tx.QueryRow(ctx, `
		SELECT to_jsonb(t), t.revision
		FROM `+table+` t
		WHERE t.id = $1::uuid AND t.user_id = $2::uuid
	`, id, userID).Scan(&raw, &revision)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, 0, false, nil
	}
	if err != nil {
		return nil, 0, false, err
	}
	return json.RawMessage(raw), revision, true, nil
}

func appliedResult(ctx context.Context, tx pgx.Tx, userID, operationID, entity, id string) (OperationResult, string, bool, error) {
	raw, revision, exists, err := fetchEntity(ctx, tx, entity, userID, id)
	if err != nil {
		return OperationResult{}, "", false, err
	}
	result := OperationResult{OperationID: operationID, Status: statusApplied}
	if exists {
		result.ServerEntity = raw
		result.ServerRevision = &revision
	}
	return result, id, true, nil
}

func alreadyAppliedResult(ctx context.Context, tx pgx.Tx, userID, operationID, entity, id string) (OperationResult, string, bool, error) {
	raw, revision, exists, err := fetchEntity(ctx, tx, entity, userID, id)
	if err != nil {
		return OperationResult{}, "", false, err
	}
	result := OperationResult{OperationID: operationID, Status: statusAlreadyApplied}
	if exists {
		result.ServerEntity = raw
		result.ServerRevision = &revision
	}
	return result, id, false, nil
}

func rejected(operationID, code, message string) OperationResult {
	return OperationResult{
		OperationID: operationID,
		Status:      statusRejected,
		Error:       &code,
		Message:     &message,
	}
}

func conflict(operationID, code, message string) OperationResult {
	return OperationResult{
		OperationID: operationID,
		Status:      statusConflict,
		Error:       &code,
		Message:     &message,
	}
}

func decodeFields(raw json.RawMessage) (map[string]json.RawMessage, error) {
	if len(raw) == 0 || string(raw) == "null" {
		return map[string]json.RawMessage{}, nil
	}
	var fields map[string]json.RawMessage
	if err := json.Unmarshal(raw, &fields); err != nil {
		return nil, err
	}
	if fields == nil {
		fields = map[string]json.RawMessage{}
	}
	return fields, nil
}

func decodeInto(fields map[string]json.RawMessage, target any) error {
	raw, err := json.Marshal(fields)
	if err != nil {
		return err
	}
	return json.Unmarshal(raw, target)
}

func onlyKeys(fields map[string]json.RawMessage, allowed ...string) bool {
	allowedSet := make(map[string]struct{}, len(allowed))
	for _, key := range allowed {
		allowedSet[key] = struct{}{}
	}
	for key := range fields {
		if _, ok := allowedSet[key]; !ok {
			return false
		}
	}
	return true
}

func hasKey(fields map[string]json.RawMessage, key string) bool {
	_, ok := fields[key]
	return ok
}

func fieldIsEmpty(value *string) bool {
	return value == nil || strings.TrimSpace(*value) == ""
}

func emptyToNil(value *string) *string {
	if value == nil {
		return nil
	}
	trimmed := strings.TrimSpace(*value)
	if trimmed == "" {
		return nil
	}
	return &trimmed
}

func syncMetaTooLong(icon, color *string) bool {
	return (icon != nil && utf8.RuneCountInString(*icon) > 32) ||
		(color != nil && utf8.RuneCountInString(*color) > 32)
}

func int32Value(value *int32) int32 {
	if value == nil {
		return 0
	}
	return *value
}

func activeOptionalAccount(ctx context.Context, tx pgx.Tx, userID string, value *string) (*string, error) {
	if fieldIsEmpty(value) {
		return nil, nil
	}
	trimmed := strings.TrimSpace(*value)
	if !isUUID(trimmed) {
		return nil, nil
	}
	ok, err := accountOwned(ctx, tx, userID, trimmed)
	if err != nil {
		return nil, err
	}
	if !ok {
		return nil, nil
	}
	return &trimmed, nil
}

func accountOwned(ctx context.Context, tx pgx.Tx, userID, accountID string) (bool, error) {
	var exists bool
	err := tx.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1 FROM accounts
			WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		)
	`, accountID, userID).Scan(&exists)
	if err != nil {
		return false, err
	}
	return exists, nil
}

func idExists(ctx context.Context, tx pgx.Tx, table, id string) (bool, error) {
	var exists bool
	err := tx.QueryRow(ctx, `SELECT EXISTS(SELECT 1 FROM `+table+` WHERE id = $1::uuid)`, id).Scan(&exists)
	if err != nil {
		return false, err
	}
	return exists, nil
}

func validAccountType(value string) bool {
	switch value {
	case "bank", "card", "credit_card", "cash", "savings", "other":
		return true
	default:
		return false
	}
}

func parseDateString(value string) (string, bool) {
	parsed, err := time.Parse("2006-01-02", strings.TrimSpace(value))
	if err != nil {
		return "", false
	}
	return parsed.Format("2006-01-02"), true
}

func optionalRecurringDate(data recurringData, key string) (*string, bool) {
	if key != "end_on" || data.EndOn == nil {
		return nil, true
	}
	if strings.TrimSpace(*data.EndOn) == "" {
		return nil, true
	}
	value, ok := parseDateString(*data.EndOn)
	if !ok {
		return nil, false
	}
	return &value, true
}

func optionalGoalDate(data goalData, key string) (*string, bool) {
	if key != "target_on" || data.TargetOn == nil {
		return nil, true
	}
	if strings.TrimSpace(*data.TargetOn) == "" {
		return nil, true
	}
	value, ok := parseDateString(*data.TargetOn)
	if !ok {
		return nil, false
	}
	return &value, true
}

func optionalDebtDate(data debtData, key string) (*string, bool) {
	if key != "due_on" || data.DueOn == nil {
		return nil, true
	}
	if strings.TrimSpace(*data.DueOn) == "" {
		return nil, true
	}
	value, ok := parseDateString(*data.DueOn)
	if !ok {
		return nil, false
	}
	return &value, true
}

func parseSpendingType(value *string) (*string, bool) {
	if value == nil {
		return nil, true
	}
	normalized := strings.ToLower(strings.TrimSpace(*value))
	if normalized == "" {
		return nil, true
	}
	switch normalized {
	case "necessary", "wants", "impulsive", "regular":
		return &normalized, true
	default:
		return nil, false
	}
}

func parseRequiredSpendingType(value *string) (string, bool) {
	if value == nil {
		return "", false
	}
	normalized := strings.ToLower(strings.TrimSpace(*value))
	switch normalized {
	case "necessary", "wants", "impulsive", "regular":
		return normalized, true
	default:
		return "", false
	}
}

func parseFrequency(value *string) (string, bool) {
	if value == nil {
		return "", false
	}
	normalized := strings.ToLower(strings.TrimSpace(*value))
	switch normalized {
	case "daily", "weekly", "monthly", "yearly":
		return normalized, true
	default:
		return "", false
	}
}

func normalizeEntity(value string) string {
	return strings.ToLower(strings.TrimSpace(value))
}

func normalizeAction(value string) string {
	normalized := strings.ToLower(strings.TrimSpace(value))
	switch normalized {
	case "create", "update", "delete":
		return normalized
	default:
		return ""
	}
}

func isUniqueViolation(err error) bool {
	var pgErr *pgconn.PgError
	return errors.As(err, &pgErr) && pgErr.Code == "23505"
}
