package goals

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/andrew/fintrack/server/internal/transactions"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"
)

var (
	ErrNotFound          = errors.New("goal not found")
	ErrAccountNotFound   = errors.New("account not found")
	ErrValidation        = errors.New("validation error")
	ErrInsufficientFunds = errors.New("insufficient funds")
	ErrInsufficientSaved = errors.New("insufficient saved amount")
	ErrGoalHasSavings    = errors.New("goal has savings")
	ErrInitialExists     = errors.New("goal already has initial savings")
	ErrOperationConflict = errors.New("operation conflict")
)

type Goal struct {
	ID                string    `json:"id"`
	Name              string    `json:"name"`
	TargetAmountMinor int64     `json:"target_amount_minor"`
	SavedAmountMinor  int64     `json:"saved_amount_minor"`
	TargetOn          *string   `json:"target_on"`
	Description       *string   `json:"description"`
	Icon              *string   `json:"icon"`
	Priority          string    `json:"priority"`
	Status            string    `json:"status"`
	IncludeInTotal    bool      `json:"include_in_total"`
	CreatedAt         time.Time `json:"created_at"`
	UpdatedAt         time.Time `json:"updated_at"`
	Revision          int64     `json:"revision"`
}

type CreateInput struct {
	Name              string
	TargetAmountMinor int64
	TargetOn          *string
	Description       *string
	Icon              *string
	Priority          string
	IncludeInTotal    bool
	InitialSavedMinor int64
	FromAccountID     string
	OperationID       string
}

type PatchInput struct {
	Name              *string
	TargetAmountMinor *int64
	TargetOn          *string
	Description       *string
	Icon              *string
	Priority          *string
	IncludeInTotal    *bool
}

type TransferInput struct {
	AccountID   string
	AmountMinor int64
	OccurredOn  string
	Note        *string
	OperationID string
}

type CreateResult struct {
	Goal       Goal                      `json:"goal"`
	InitialTx  *transactions.Transaction `json:"initial_tx,omitempty"`
	WasCreated bool                      `json:"-"`
}

type TransferResult struct {
	Goal       Goal                     `json:"goal"`
	Tx         transactions.Transaction `json:"tx"`
	WasCreated bool                     `json:"-"`
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const goalColumns = `
	id::text,
	name,
	target_amount_minor,
	saved_amount_minor,
	target_on,
	description,
	icon,
	priority,
	status,
	include_in_total,
	created_at,
	updated_at,
	revision
`

const txColumns = `
	id::text,
	type,
	amount_minor,
	account_id::text,
	category,
	note,
	occurred_on,
	spending_type,
	is_recurring,
	reverses_transaction_id::text,
	operation_id::text,
	created_at,
	updated_at,
	revision
`

type storedTx struct {
	Tx        transactions.Transaction
	OpGroupID *string
}

func scanGoal(row interface{ Scan(...any) error }, goal *Goal) error {
	var targetOn pgtype.Date
	if err := row.Scan(
		&goal.ID,
		&goal.Name,
		&goal.TargetAmountMinor,
		&goal.SavedAmountMinor,
		&targetOn,
		&goal.Description,
		&goal.Icon,
		&goal.Priority,
		&goal.Status,
		&goal.IncludeInTotal,
		&goal.CreatedAt,
		&goal.UpdatedAt,
		&goal.Revision,
	); err != nil {
		return err
	}
	if targetOn.Valid {
		value := targetOn.Time.Format("2006-01-02")
		goal.TargetOn = &value
	}
	return nil
}

func scanStoredTx(row interface{ Scan(...any) error }, stored *storedTx) error {
	var occurredOn time.Time
	if err := row.Scan(
		&stored.Tx.ID,
		&stored.Tx.Type,
		&stored.Tx.AmountMinor,
		&stored.Tx.AccountID,
		&stored.Tx.Category,
		&stored.Tx.Note,
		&occurredOn,
		&stored.Tx.SpendingType,
		&stored.Tx.IsRecurring,
		&stored.Tx.ReversesTransactionID,
		&stored.Tx.OperationID,
		&stored.Tx.CreatedAt,
		&stored.Tx.UpdatedAt,
		&stored.Tx.Revision,
		&stored.OpGroupID,
	); err != nil {
		return err
	}
	stored.Tx.OccurredOn = occurredOn.Format("2006-01-02")
	return nil
}

func (s *Service) List(ctx context.Context, userID, status string) ([]Goal, error) {
	query := `
		SELECT ` + goalColumns + `
		FROM goals
		WHERE user_id = $1::uuid AND deleted_at IS NULL
	`
	args := []any{userID}

	if strings.TrimSpace(status) != "" {
		normalized, err := normalizeStatus(status)
		if err != nil {
			return nil, err
		}
		query += " AND status = $2"
		args = append(args, normalized)
	}
	query += `
		ORDER BY CASE priority
			WHEN 'high' THEN 3
			WHEN 'medium' THEN 2
			ELSE 1
		END DESC, created_at DESC
	`

	rows, err := s.pool.Query(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Goal, 0)
	for rows.Next() {
		var goal Goal
		if err := scanGoal(rows, &goal); err != nil {
			return nil, err
		}
		items = append(items, goal)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Get(ctx context.Context, userID, goalID string) (Goal, error) {
	if !isUUID(goalID) {
		return Goal{}, ErrNotFound
	}
	return findGoalActive(ctx, s.pool, userID, goalID)
}

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (CreateResult, error) {
	name := strings.TrimSpace(input.Name)
	if name == "" {
		return CreateResult{}, fmt.Errorf("%w: name is required", ErrValidation)
	}
	if input.TargetAmountMinor <= 0 {
		return CreateResult{}, fmt.Errorf("%w: target_amount_minor must be positive", ErrValidation)
	}
	if input.InitialSavedMinor < 0 {
		return CreateResult{}, fmt.Errorf("%w: initial_saved_minor must be non-negative", ErrValidation)
	}
	priority, err := normalizePriority(input.Priority)
	if err != nil {
		return CreateResult{}, err
	}
	targetOn, err := normalizeOptionalDate(input.TargetOn)
	if err != nil {
		return CreateResult{}, err
	}
	description := normalizeOptionalString(input.Description)
	icon := normalizeOptionalString(input.Icon)

	if input.InitialSavedMinor > 0 {
		if !isUUID(input.FromAccountID) {
			return CreateResult{}, fmt.Errorf("%w: from_account_id is required for initial savings", ErrValidation)
		}
		if !isUUID(input.OperationID) {
			return CreateResult{}, fmt.Errorf("%w: operation_id is required for initial savings", ErrValidation)
		}
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return CreateResult{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	if input.InitialSavedMinor > 0 {
		existing, found, err := findTxByOperation(ctx, tx, userID, input.OperationID)
		if err != nil {
			return CreateResult{}, err
		}
		if found {
			return buildInitialResult(ctx, tx, userID, existing)
		}
	}

	status := statusFor(input.InitialSavedMinor, input.TargetAmountMinor)
	var goal Goal
	err = scanGoal(tx.QueryRow(ctx, `
		INSERT INTO goals (
			user_id, name, target_amount_minor, saved_amount_minor,
			target_on, description, icon, priority, status, include_in_total
		)
		VALUES ($1::uuid, $2, $3, $4, $5::date, $6, $7, $8, $9, $10)
		RETURNING `+goalColumns+`
	`, userID, name, input.TargetAmountMinor, input.InitialSavedMinor,
		targetOn, description, icon, priority, status, input.IncludeInTotal), &goal)
	if err != nil {
		return CreateResult{}, err
	}

	if input.InitialSavedMinor == 0 {
		if err := tx.Commit(ctx); err != nil {
			return CreateResult{}, err
		}
		return CreateResult{Goal: goal, WasCreated: true}, nil
	}

	var accountBalance int64
	err = tx.QueryRow(ctx, `
		SELECT balance_minor
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, input.FromAccountID, userID).Scan(&accountBalance)
	if errors.Is(err, pgx.ErrNoRows) {
		return CreateResult{}, ErrAccountNotFound
	}
	if err != nil {
		return CreateResult{}, err
	}
	if accountBalance < input.InitialSavedMinor {
		return CreateResult{}, ErrInsufficientFunds
	}

	var initialTx storedTx
	err = scanStoredTx(tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, type, amount_minor, category, note,
			occurred_on, spending_type, is_recurring, op_group_id, operation_id
		)
		VALUES (
			$1::uuid, $2::uuid, 'goal_initial', $3, 'goal', 'initial',
			$4::date, NULL, false, $5::uuid, $6::uuid
		)
		RETURNING `+txColumns+`, op_group_id::text
	`, userID, input.FromAccountID, input.InitialSavedMinor,
		time.Now().UTC().Format("2006-01-02"), goal.ID, input.OperationID), &initialTx)
	if errors.Is(err, pgx.ErrNoRows) {
		return CreateResult{}, ErrOperationConflict
	}
	if err != nil {
		return CreateResult{}, err
	}

	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor - $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid
	`, input.InitialSavedMinor, input.FromAccountID, userID)
	if err != nil {
		return CreateResult{}, err
	}
	if tag.RowsAffected() != 1 {
		return CreateResult{}, ErrAccountNotFound
	}

	if err := tx.Commit(ctx); err != nil {
		return CreateResult{}, err
	}
	return CreateResult{
		Goal:       goal,
		InitialTx:  &initialTx.Tx,
		WasCreated: true,
	}, nil
}

// CreateInitial records the initial savings for an already existing goal.
// It is used by sync push (goal_initial) and is idempotent by operation_id.
func (s *Service) CreateInitial(ctx context.Context, userID, goalID, fromAccountID string, amountMinor int64, occurredOn, operationID string) (TransferResult, error) {
	if !isUUID(goalID) {
		return TransferResult{}, ErrNotFound
	}
	if !isUUID(fromAccountID) {
		return TransferResult{}, fmt.Errorf("%w: from_account_id must be a UUID", ErrValidation)
	}
	if !isUUID(operationID) {
		return TransferResult{}, fmt.Errorf("%w: operation_id must be a UUID", ErrValidation)
	}
	if amountMinor <= 0 {
		return TransferResult{}, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
	}
	date, err := normalizeDate(occurredOn)
	if err != nil {
		return TransferResult{}, err
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return TransferResult{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	existing, found, err := findTxByOperation(ctx, tx, userID, operationID)
	if err != nil {
		return TransferResult{}, err
	}
	if found {
		return buildTransferResult(ctx, tx, userID, goalID, existing, "goal_initial", true)
	}

	var goal Goal
	err = scanGoal(tx.QueryRow(ctx, `
		SELECT `+goalColumns+`
		FROM goals
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, goalID, userID), &goal)
	if errors.Is(err, pgx.ErrNoRows) {
		return TransferResult{}, ErrNotFound
	}
	if err != nil {
		return TransferResult{}, err
	}

	// Re-check after locking the goal to serialize concurrent retries.
	existing, found, err = findTxByOperation(ctx, tx, userID, operationID)
	if err != nil {
		return TransferResult{}, err
	}
	if found {
		return buildTransferResult(ctx, tx, userID, goalID, existing, "goal_initial", true)
	}

	var hasInitial bool
	err = tx.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1 FROM tx
			WHERE user_id = $1::uuid
			  AND type = 'goal_initial'
			  AND op_group_id = $2::uuid
			  AND deleted_at IS NULL
		)
	`, userID, goalID).Scan(&hasInitial)
	if err != nil {
		return TransferResult{}, err
	}
	if hasInitial {
		return TransferResult{}, ErrInitialExists
	}

	var accountBalance int64
	err = tx.QueryRow(ctx, `
		SELECT balance_minor
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, fromAccountID, userID).Scan(&accountBalance)
	if errors.Is(err, pgx.ErrNoRows) {
		return TransferResult{}, ErrAccountNotFound
	}
	if err != nil {
		return TransferResult{}, err
	}
	if accountBalance < amountMinor {
		return TransferResult{}, ErrInsufficientFunds
	}

	newSaved := goal.SavedAmountMinor + amountMinor
	newStatus := statusFor(newSaved, goal.TargetAmountMinor)

	var stored storedTx
	err = scanStoredTx(tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, type, amount_minor, category, note,
			occurred_on, spending_type, is_recurring, op_group_id, operation_id
		)
		VALUES (
			$1::uuid, $2::uuid, 'goal_initial', $3, 'goal', 'initial',
			$4::date, NULL, false, $5::uuid, $6::uuid
		)
		RETURNING `+txColumns+`, op_group_id::text
	`, userID, fromAccountID, amountMinor, date, goalID, operationID), &stored)
	if errors.Is(err, pgx.ErrNoRows) {
		return TransferResult{}, ErrOperationConflict
	}
	if err != nil {
		return TransferResult{}, err
	}

	var updatedGoal Goal
	err = scanGoal(tx.QueryRow(ctx, `
		UPDATE goals
		SET saved_amount_minor = $1,
		    status = $2,
		    updated_at = now(),
		    revision = revision + 1
		WHERE id = $3::uuid AND user_id = $4::uuid AND deleted_at IS NULL
		RETURNING `+goalColumns+`
	`, newSaved, newStatus, goalID, userID), &updatedGoal)
	if err != nil {
		return TransferResult{}, err
	}

	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor - $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid
	`, amountMinor, fromAccountID, userID)
	if err != nil {
		return TransferResult{}, err
	}
	if tag.RowsAffected() != 1 {
		return TransferResult{}, ErrAccountNotFound
	}

	if err := tx.Commit(ctx); err != nil {
		return TransferResult{}, err
	}
	return TransferResult{Goal: updatedGoal, Tx: stored.Tx, WasCreated: true}, nil
}

func (s *Service) Patch(ctx context.Context, userID, goalID string, input PatchInput) (Goal, error) {
	if !isUUID(goalID) {
		return Goal{}, ErrNotFound
	}

	current, err := s.Get(ctx, userID, goalID)
	if err != nil {
		return Goal{}, err
	}

	sets := make([]string, 0, 8)
	args := make([]any, 0, 10)
	argIndex := 1

	if input.Name != nil {
		value := strings.TrimSpace(*input.Name)
		if value == "" {
			return Goal{}, fmt.Errorf("%w: name cannot be empty", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("name = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	targetAmount := current.TargetAmountMinor
	if input.TargetAmountMinor != nil {
		if *input.TargetAmountMinor <= 0 {
			return Goal{}, fmt.Errorf("%w: target_amount_minor must be positive", ErrValidation)
		}
		targetAmount = *input.TargetAmountMinor
		sets = append(sets, fmt.Sprintf("target_amount_minor = $%d", argIndex))
		args = append(args, targetAmount)
		argIndex++
	}
	if input.TargetOn != nil {
		value, err := normalizeOptionalDate(input.TargetOn)
		if err != nil {
			return Goal{}, err
		}
		sets = append(sets, fmt.Sprintf("target_on = $%d::date", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.Description != nil {
		value := normalizeOptionalString(input.Description)
		sets = append(sets, fmt.Sprintf("description = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.Icon != nil {
		value := normalizeOptionalString(input.Icon)
		sets = append(sets, fmt.Sprintf("icon = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.Priority != nil {
		value, err := normalizePriority(*input.Priority)
		if err != nil {
			return Goal{}, err
		}
		sets = append(sets, fmt.Sprintf("priority = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.IncludeInTotal != nil {
		sets = append(sets, fmt.Sprintf("include_in_total = $%d", argIndex))
		args = append(args, *input.IncludeInTotal)
		argIndex++
	}

	if len(sets) == 0 {
		return current, nil
	}

	sets = append(sets, fmt.Sprintf("status = $%d", argIndex))
	args = append(args, statusFor(current.SavedAmountMinor, targetAmount))
	argIndex++
	sets = append(sets, "updated_at = now()", "revision = revision + 1")
	args = append(args, goalID, userID)

	query := `
		UPDATE goals
		SET ` + strings.Join(sets, ", ") + `
		WHERE id = $` + fmt.Sprintf("%d", argIndex) + `::uuid
		  AND user_id = $` + fmt.Sprintf("%d", argIndex+1) + `::uuid
		  AND deleted_at IS NULL
		RETURNING ` + goalColumns

	var goal Goal
	err = scanGoal(s.pool.QueryRow(ctx, query, args...), &goal)
	if errors.Is(err, pgx.ErrNoRows) {
		return Goal{}, ErrNotFound
	}
	if err != nil {
		return Goal{}, err
	}
	return goal, nil
}

func (s *Service) Delete(ctx context.Context, userID, goalID string) error {
	if !isUUID(goalID) {
		return ErrNotFound
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	var goal Goal
	err = scanGoal(tx.QueryRow(ctx, `
		SELECT `+goalColumns+`
		FROM goals
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, goalID, userID), &goal)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrNotFound
	}
	if err != nil {
		return err
	}
	if goal.SavedAmountMinor > 0 {
		return ErrGoalHasSavings
	}

	tag, err := tx.Exec(ctx, `
		UPDATE goals
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, goalID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrNotFound
	}

	return tx.Commit(ctx)
}

func (s *Service) Deposit(ctx context.Context, userID, goalID string, input TransferInput) (TransferResult, error) {
	return s.transfer(ctx, userID, goalID, input, true)
}

func (s *Service) Withdraw(ctx context.Context, userID, goalID string, input TransferInput) (TransferResult, error) {
	return s.transfer(ctx, userID, goalID, input, false)
}

func (s *Service) transfer(ctx context.Context, userID, goalID string, input TransferInput, isDeposit bool) (TransferResult, error) {
	if !isUUID(goalID) {
		return TransferResult{}, ErrNotFound
	}
	if !isUUID(input.AccountID) {
		return TransferResult{}, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
	}
	if !isUUID(input.OperationID) {
		return TransferResult{}, fmt.Errorf("%w: operation_id must be a UUID", ErrValidation)
	}
	if input.AmountMinor <= 0 {
		return TransferResult{}, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
	}
	occurredOn, err := normalizeDate(input.OccurredOn)
	if err != nil {
		return TransferResult{}, err
	}
	note := normalizeOptionalString(input.Note)
	transactionType := "goal_withdraw"
	if isDeposit {
		transactionType = "goal_deposit"
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return TransferResult{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	existing, found, err := findTxByOperation(ctx, tx, userID, input.OperationID)
	if err != nil {
		return TransferResult{}, err
	}
	if found {
		return buildTransferResult(ctx, tx, userID, goalID, existing, transactionType, isDeposit)
	}

	var goal Goal
	err = scanGoal(tx.QueryRow(ctx, `
		SELECT `+goalColumns+`
		FROM goals
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, goalID, userID), &goal)
	if errors.Is(err, pgx.ErrNoRows) {
		return TransferResult{}, ErrNotFound
	}
	if err != nil {
		return TransferResult{}, err
	}

	// Re-check after locking the goal to serialize concurrent retries.
	existing, found, err = findTxByOperation(ctx, tx, userID, input.OperationID)
	if err != nil {
		return TransferResult{}, err
	}
	if found {
		return buildTransferResult(ctx, tx, userID, goalID, existing, transactionType, isDeposit)
	}

	var accountBalance int64
	err = tx.QueryRow(ctx, `
		SELECT balance_minor
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, input.AccountID, userID).Scan(&accountBalance)
	if errors.Is(err, pgx.ErrNoRows) {
		return TransferResult{}, ErrAccountNotFound
	}
	if err != nil {
		return TransferResult{}, err
	}

	newSaved := goal.SavedAmountMinor
	balanceDelta := int64(0)
	if isDeposit {
		if input.AmountMinor > accountBalance {
			return TransferResult{}, ErrInsufficientFunds
		}
		newSaved += input.AmountMinor
		balanceDelta = -input.AmountMinor
	} else {
		if input.AmountMinor > goal.SavedAmountMinor {
			return TransferResult{}, ErrInsufficientSaved
		}
		newSaved -= input.AmountMinor
		balanceDelta = input.AmountMinor
	}
	newStatus := statusFor(newSaved, goal.TargetAmountMinor)

	var stored storedTx
	err = scanStoredTx(tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, type, amount_minor, category, note,
			occurred_on, spending_type, is_recurring, op_group_id, operation_id
		)
		VALUES (
			$1::uuid, $2::uuid, $3, $4, 'goal', $5,
			$6::date, NULL, false, $7::uuid, $8::uuid
		)
		RETURNING `+txColumns+`, op_group_id::text
	`, userID, input.AccountID, transactionType, input.AmountMinor, note,
		occurredOn, goalID, input.OperationID), &stored)
	if errors.Is(err, pgx.ErrNoRows) {
		return TransferResult{}, ErrOperationConflict
	}
	if err != nil {
		return TransferResult{}, err
	}

	var updatedGoal Goal
	err = scanGoal(tx.QueryRow(ctx, `
		UPDATE goals
		SET saved_amount_minor = $1,
		    status = $2,
		    updated_at = now(),
		    revision = revision + 1
		WHERE id = $3::uuid AND user_id = $4::uuid AND deleted_at IS NULL
		RETURNING `+goalColumns+`
	`, newSaved, newStatus, goalID, userID), &updatedGoal)
	if err != nil {
		return TransferResult{}, err
	}

	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid
	`, balanceDelta, input.AccountID, userID)
	if err != nil {
		return TransferResult{}, err
	}
	if tag.RowsAffected() != 1 {
		return TransferResult{}, ErrAccountNotFound
	}

	if err := tx.Commit(ctx); err != nil {
		return TransferResult{}, err
	}
	return TransferResult{Goal: updatedGoal, Tx: stored.Tx, WasCreated: true}, nil
}

func buildInitialResult(ctx context.Context, tx pgx.Tx, userID string, stored storedTx) (CreateResult, error) {
	if stored.Tx.Type != "goal_initial" || stored.OpGroupID == nil {
		return CreateResult{}, ErrOperationConflict
	}
	goal, err := findGoalActive(ctx, tx, userID, *stored.OpGroupID)
	if err != nil {
		return CreateResult{}, err
	}
	return CreateResult{Goal: goal, InitialTx: &stored.Tx, WasCreated: false}, nil
}

func buildTransferResult(ctx context.Context, tx pgx.Tx, userID, goalID string, stored storedTx, expectedType string, isDeposit bool) (TransferResult, error) {
	if stored.Tx.Type != expectedType || stored.OpGroupID == nil || *stored.OpGroupID != goalID {
		return TransferResult{}, ErrOperationConflict
	}
	goal, err := findGoalActive(ctx, tx, userID, goalID)
	if err != nil {
		return TransferResult{}, err
	}
	return TransferResult{Goal: goal, Tx: stored.Tx, WasCreated: false}, nil
}

func findGoalActive(ctx context.Context, db interface {
	QueryRow(context.Context, string, ...any) pgx.Row
}, userID, goalID string) (Goal, error) {
	var goal Goal
	err := scanGoal(db.QueryRow(ctx, `
		SELECT `+goalColumns+`
		FROM goals
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, goalID, userID), &goal)
	if errors.Is(err, pgx.ErrNoRows) {
		return Goal{}, ErrNotFound
	}
	if err != nil {
		return Goal{}, err
	}
	return goal, nil
}

func findTxByOperation(ctx context.Context, tx pgx.Tx, userID, operationID string) (storedTx, bool, error) {
	var stored storedTx
	err := scanStoredTx(tx.QueryRow(ctx, `
		SELECT `+txColumns+`, op_group_id::text
		FROM tx
		WHERE operation_id = $1::uuid AND user_id = $2::uuid
	`, operationID, userID), &stored)
	if errors.Is(err, pgx.ErrNoRows) {
		return storedTx{}, false, nil
	}
	if err != nil {
		return storedTx{}, false, err
	}
	return stored, true, nil
}

func normalizePriority(value string) (string, error) {
	normalized := strings.ToLower(strings.TrimSpace(value))
	if normalized == "" {
		return "medium", nil
	}
	switch normalized {
	case "low", "medium", "high":
		return normalized, nil
	default:
		return "", fmt.Errorf("%w: priority must be low, medium, or high", ErrValidation)
	}
}

func normalizeStatus(value string) (string, error) {
	normalized := strings.ToLower(strings.TrimSpace(value))
	switch normalized {
	case "active", "completed":
		return normalized, nil
	default:
		return "", fmt.Errorf("%w: status must be active or completed", ErrValidation)
	}
}

func statusFor(saved, target int64) string {
	if saved >= target {
		return "completed"
	}
	return "active"
}

func normalizeDate(value string) (string, error) {
	parsed, err := time.Parse("2006-01-02", strings.TrimSpace(value))
	if err != nil {
		return "", fmt.Errorf("%w: date must be YYYY-MM-DD", ErrValidation)
	}
	return parsed.Format("2006-01-02"), nil
}

func normalizeOptionalDate(value *string) (*string, error) {
	if value == nil {
		return nil, nil
	}
	trimmed := strings.TrimSpace(*value)
	if trimmed == "" {
		return nil, nil
	}
	normalized, err := normalizeDate(trimmed)
	if err != nil {
		return nil, err
	}
	return &normalized, nil
}

func normalizeOptionalString(value *string) *string {
	if value == nil {
		return nil
	}
	normalized := strings.TrimSpace(*value)
	if normalized == "" {
		return nil
	}
	return &normalized
}

func isUUID(value string) bool {
	if len(value) != 36 {
		return false
	}
	for i := 0; i < len(value); i++ {
		switch i {
		case 8, 13, 18, 23:
			if value[i] != '-' {
				return false
			}
		default:
			char := value[i]
			if !((char >= '0' && char <= '9') ||
				(char >= 'a' && char <= 'f') ||
				(char >= 'A' && char <= 'F')) {
				return false
			}
		}
	}
	return true
}
