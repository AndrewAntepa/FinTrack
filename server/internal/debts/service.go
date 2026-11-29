package debts

import (
	"context"
	"crypto/sha1"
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
	ErrNotFound          = errors.New("debt not found")
	ErrAccountNotFound   = errors.New("account not found")
	ErrValidation        = errors.New("validation error")
	ErrOverpayment       = errors.New("overpayment")
	ErrHasRepayments     = errors.New("debt has repayments")
	ErrOperationConflict = errors.New("operation conflict")
)

type Debt struct {
	ID                   string    `json:"id"`
	Counterparty         string    `json:"counterparty"`
	Direction            string    `json:"direction"`
	OriginalAmountMinor  int64     `json:"original_amount_minor"`
	RemainingAmountMinor int64     `json:"remaining_amount_minor"`
	Description          *string   `json:"description"`
	DueOn                *string   `json:"due_on"`
	CreatedAt            time.Time `json:"created_at"`
	UpdatedAt            time.Time `json:"updated_at"`
	Revision             int64     `json:"revision"`
}

type Repayment struct {
	ID          string    `json:"id"`
	DebtID      string    `json:"debt_id"`
	AccountID   string    `json:"account_id"`
	AmountMinor int64     `json:"amount_minor"`
	OccurredOn  string    `json:"occurred_on"`
	Note        *string   `json:"note"`
	OperationID string    `json:"operation_id"`
	TxID        string    `json:"tx_id"`
	CreatedAt   time.Time `json:"created_at"`
}

type CreateInput struct {
	Counterparty        string
	Direction           string
	OriginalAmountMinor int64
	Description         *string
	DueOn               *string
}

type PatchInput struct {
	Counterparty *string
	Description  *string
	DueOn        *string
}

type RepaymentInput struct {
	AccountID   string
	AmountMinor int64
	OccurredOn  string
	Note        *string
	OperationID string
}

type RepaymentResult struct {
	Debt      Debt                     `json:"debt"`
	Repayment Repayment                `json:"repayment"`
	Tx        transactions.Transaction `json:"tx"`
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const debtColumns = `
	id::text,
	counterparty,
	direction,
	original_amount_minor,
	remaining_amount_minor,
	description,
	due_on,
	created_at,
	updated_at,
	revision
`

const repaymentColumns = `
	id::text,
	debt_id::text,
	account_id::text,
	amount_minor,
	occurred_on,
	note,
	operation_id::text,
	tx_id::text,
	created_at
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

func scanDebt(row interface{ Scan(...any) error }, debt *Debt) error {
	var dueOn pgtype.Date
	if err := row.Scan(
		&debt.ID,
		&debt.Counterparty,
		&debt.Direction,
		&debt.OriginalAmountMinor,
		&debt.RemainingAmountMinor,
		&debt.Description,
		&dueOn,
		&debt.CreatedAt,
		&debt.UpdatedAt,
		&debt.Revision,
	); err != nil {
		return err
	}
	if dueOn.Valid {
		value := dueOn.Time.Format("2006-01-02")
		debt.DueOn = &value
	}
	return nil
}

func scanRepayment(row interface{ Scan(...any) error }, repayment *Repayment) error {
	var occurredOn time.Time
	if err := row.Scan(
		&repayment.ID,
		&repayment.DebtID,
		&repayment.AccountID,
		&repayment.AmountMinor,
		&occurredOn,
		&repayment.Note,
		&repayment.OperationID,
		&repayment.TxID,
		&repayment.CreatedAt,
	); err != nil {
		return err
	}
	repayment.OccurredOn = occurredOn.Format("2006-01-02")
	return nil
}

func scanTx(row interface{ Scan(...any) error }, transaction *transactions.Transaction) error {
	var occurredOn time.Time
	if err := row.Scan(
		&transaction.ID,
		&transaction.Type,
		&transaction.AmountMinor,
		&transaction.AccountID,
		&transaction.Category,
		&transaction.Note,
		&occurredOn,
		&transaction.SpendingType,
		&transaction.IsRecurring,
		&transaction.ReversesTransactionID,
		&transaction.OperationID,
		&transaction.CreatedAt,
		&transaction.UpdatedAt,
		&transaction.Revision,
	); err != nil {
		return err
	}
	transaction.OccurredOn = occurredOn.Format("2006-01-02")
	return nil
}

func (s *Service) List(ctx context.Context, userID, direction string) ([]Debt, error) {
	query := `
		SELECT ` + debtColumns + `
		FROM debts
		WHERE user_id = $1::uuid AND deleted_at IS NULL
	`
	args := []any{userID}

	if strings.TrimSpace(direction) != "" {
		normalized, err := normalizeDirection(direction)
		if err != nil {
			return nil, err
		}
		query += " AND direction = $2"
		args = append(args, normalized)
	}
	query += " ORDER BY created_at DESC"

	rows, err := s.pool.Query(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Debt, 0)
	for rows.Next() {
		var debt Debt
		if err := scanDebt(rows, &debt); err != nil {
			return nil, err
		}
		items = append(items, debt)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Get(ctx context.Context, userID, debtID string) (Debt, error) {
	if !isUUID(debtID) {
		return Debt{}, ErrNotFound
	}

	var debt Debt
	err := scanDebt(s.pool.QueryRow(ctx, `
		SELECT `+debtColumns+`
		FROM debts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, debtID, userID), &debt)
	if errors.Is(err, pgx.ErrNoRows) {
		return Debt{}, ErrNotFound
	}
	if err != nil {
		return Debt{}, err
	}
	return debt, nil
}

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (Debt, error) {
	counterparty := strings.TrimSpace(input.Counterparty)
	if counterparty == "" {
		return Debt{}, fmt.Errorf("%w: counterparty is required", ErrValidation)
	}
	direction, err := normalizeDirection(input.Direction)
	if err != nil {
		return Debt{}, err
	}
	if input.OriginalAmountMinor <= 0 {
		return Debt{}, fmt.Errorf("%w: original_amount_minor must be positive", ErrValidation)
	}
	dueOn, err := normalizeOptionalDate(input.DueOn)
	if err != nil {
		return Debt{}, err
	}
	description := normalizeOptionalString(input.Description)

	var debt Debt
	err = scanDebt(s.pool.QueryRow(ctx, `
		INSERT INTO debts (
			user_id, counterparty, direction, original_amount_minor,
			remaining_amount_minor, description, due_on
		)
		VALUES ($1::uuid, $2, $3, $4, $4, $5, $6::date)
		RETURNING `+debtColumns+`
	`, userID, counterparty, direction, input.OriginalAmountMinor, description, dueOn), &debt)
	if err != nil {
		return Debt{}, err
	}
	return debt, nil
}

func (s *Service) Patch(ctx context.Context, userID, debtID string, input PatchInput) (Debt, error) {
	if !isUUID(debtID) {
		return Debt{}, ErrNotFound
	}

	sets := make([]string, 0, 4)
	args := make([]any, 0, 6)
	argIndex := 1

	if input.Counterparty != nil {
		value := strings.TrimSpace(*input.Counterparty)
		if value == "" {
			return Debt{}, fmt.Errorf("%w: counterparty cannot be empty", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("counterparty = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.Description != nil {
		sets = append(sets, fmt.Sprintf("description = $%d", argIndex))
		args = append(args, *input.Description)
		argIndex++
	}
	if input.DueOn != nil {
		dueOn, err := normalizeOptionalDate(input.DueOn)
		if err != nil {
			return Debt{}, err
		}
		sets = append(sets, fmt.Sprintf("due_on = $%d::date", argIndex))
		args = append(args, dueOn)
		argIndex++
	}

	if len(sets) == 0 {
		return s.Get(ctx, userID, debtID)
	}

	sets = append(sets, "updated_at = now()", "revision = revision + 1")
	args = append(args, debtID, userID)

	query := `
		UPDATE debts
		SET ` + strings.Join(sets, ", ") + `
		WHERE id = $` + fmt.Sprintf("%d", argIndex) + `::uuid
		  AND user_id = $` + fmt.Sprintf("%d", argIndex+1) + `::uuid
		  AND deleted_at IS NULL
		RETURNING ` + debtColumns

	var debt Debt
	err := scanDebt(s.pool.QueryRow(ctx, query, args...), &debt)
	if errors.Is(err, pgx.ErrNoRows) {
		return Debt{}, ErrNotFound
	}
	if err != nil {
		return Debt{}, err
	}
	return debt, nil
}

func (s *Service) Delete(ctx context.Context, userID, debtID string) error {
	if !isUUID(debtID) {
		return ErrNotFound
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	var debt Debt
	err = scanDebt(tx.QueryRow(ctx, `
		SELECT `+debtColumns+`
		FROM debts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, debtID, userID), &debt)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrNotFound
	}
	if err != nil {
		return err
	}

	var repaymentCount int
	if err := tx.QueryRow(ctx, `
		SELECT COUNT(*) FROM debt_repayments WHERE debt_id = $1::uuid
	`, debtID).Scan(&repaymentCount); err != nil {
		return err
	}
	if repaymentCount > 0 {
		return ErrHasRepayments
	}

	tag, err := tx.Exec(ctx, `
		UPDATE debts
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, debtID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrNotFound
	}

	return tx.Commit(ctx)
}

func (s *Service) ListRepayments(ctx context.Context, userID, debtID string) ([]Repayment, error) {
	if !isUUID(debtID) {
		return nil, ErrNotFound
	}

	var exists bool
	err := s.pool.QueryRow(ctx, `
		SELECT true
		FROM debts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, debtID, userID).Scan(&exists)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}

	rows, err := s.pool.Query(ctx, `
		SELECT `+repaymentColumns+`
		FROM debt_repayments
		WHERE debt_id = $1::uuid
		ORDER BY occurred_on DESC, created_at DESC
	`, debtID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Repayment, 0)
	for rows.Next() {
		var repayment Repayment
		if err := scanRepayment(rows, &repayment); err != nil {
			return nil, err
		}
		items = append(items, repayment)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) CreateRepayment(ctx context.Context, userID, debtID string, input RepaymentInput) (RepaymentResult, bool, error) {
	if !isUUID(debtID) {
		return RepaymentResult{}, false, ErrNotFound
	}
	if !isUUID(input.AccountID) {
		return RepaymentResult{}, false, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
	}
	if !isUUID(input.OperationID) {
		return RepaymentResult{}, false, fmt.Errorf("%w: operation_id must be a UUID", ErrValidation)
	}
	if input.AmountMinor <= 0 {
		return RepaymentResult{}, false, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
	}
	occurredOn, err := normalizeDate(input.OccurredOn)
	if err != nil {
		return RepaymentResult{}, false, err
	}
	note := normalizeOptionalString(input.Note)
	baseOperationID := strings.ToLower(strings.TrimSpace(input.OperationID))
	derivedOperationID := uuidv5(baseOperationID + ":debt_repayment")

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return RepaymentResult{}, false, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	existing, found, err := findRepayment(ctx, tx, input.OperationID)
	if err != nil {
		return RepaymentResult{}, false, err
	}
	if found {
		if existing.DebtID != debtID {
			return RepaymentResult{}, false, ErrOperationConflict
		}
		return s.buildRepaymentResult(ctx, tx, userID, debtID, existing)
	}

	var debt Debt
	err = scanDebt(tx.QueryRow(ctx, `
		SELECT `+debtColumns+`
		FROM debts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, debtID, userID), &debt)
	if errors.Is(err, pgx.ErrNoRows) {
		return RepaymentResult{}, false, ErrNotFound
	}
	if err != nil {
		return RepaymentResult{}, false, err
	}

	// Re-check after locking the debt to serialize concurrent retries.
	existing, found, err = findRepayment(ctx, tx, input.OperationID)
	if err != nil {
		return RepaymentResult{}, false, err
	}
	if found {
		if existing.DebtID != debtID {
			return RepaymentResult{}, false, ErrOperationConflict
		}
		return s.buildRepaymentResult(ctx, tx, userID, debtID, existing)
	}

	if input.AmountMinor > debt.RemainingAmountMinor {
		return RepaymentResult{}, false, ErrOverpayment
	}

	var accountBalance int64
	err = tx.QueryRow(ctx, `
		SELECT balance_minor
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, input.AccountID, userID).Scan(&accountBalance)
	if errors.Is(err, pgx.ErrNoRows) {
		return RepaymentResult{}, false, ErrAccountNotFound
	}
	if err != nil {
		return RepaymentResult{}, false, err
	}

	var txExists bool
	err = tx.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1 FROM tx
			WHERE operation_id IN ($1::uuid, $2::uuid)
			   OR op_group_id = $3::uuid
		)
	`, baseOperationID, derivedOperationID, baseOperationID).Scan(&txExists)
	if err != nil {
		return RepaymentResult{}, false, err
	}
	if txExists {
		return RepaymentResult{}, false, ErrOperationConflict
	}

	var transaction transactions.Transaction
	err = scanTx(tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, type, amount_minor, category, note,
			occurred_on, spending_type, is_recurring, op_group_id, operation_id
		)
		VALUES (
			$1::uuid, $2::uuid, 'debt_repayment', $3, 'debt', $4,
			$5::date, NULL, false, $6::uuid, $7::uuid
		)
		RETURNING `+txColumns+`
	`, userID, input.AccountID, input.AmountMinor, note, occurredOn, baseOperationID, derivedOperationID), &transaction)
	if err != nil {
		return RepaymentResult{}, false, err
	}

	var repayment Repayment
	err = scanRepayment(tx.QueryRow(ctx, `
		INSERT INTO debt_repayments (
			debt_id, account_id, amount_minor, occurred_on, note, operation_id, tx_id
		)
		VALUES ($1::uuid, $2::uuid, $3, $4::date, $5, $6::uuid, $7::uuid)
		RETURNING `+repaymentColumns+`
	`, debtID, input.AccountID, input.AmountMinor, occurredOn, note, baseOperationID, transaction.ID), &repayment)
	if err != nil {
		return RepaymentResult{}, false, err
	}

	var updatedDebt Debt
	err = scanDebt(tx.QueryRow(ctx, `
		UPDATE debts
		SET remaining_amount_minor = remaining_amount_minor - $1,
		    updated_at = now(),
		    revision = revision + 1
		WHERE id = $2::uuid AND user_id = $3::uuid AND deleted_at IS NULL
		RETURNING `+debtColumns+`
	`, input.AmountMinor, debtID, userID), &updatedDebt)
	if err != nil {
		return RepaymentResult{}, false, err
	}

	balanceDelta := -input.AmountMinor
	if debt.Direction == "owed_to_me" {
		balanceDelta = input.AmountMinor
	}
	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid
	`, balanceDelta, input.AccountID, userID)
	if err != nil {
		return RepaymentResult{}, false, err
	}
	if tag.RowsAffected() != 1 {
		return RepaymentResult{}, false, ErrAccountNotFound
	}

	if err := tx.Commit(ctx); err != nil {
		return RepaymentResult{}, false, err
	}

	return RepaymentResult{
		Debt:      updatedDebt,
		Repayment: repayment,
		Tx:        transaction,
	}, true, nil
}

func (s *Service) buildRepaymentResult(ctx context.Context, tx pgx.Tx, userID, debtID string, repayment Repayment) (RepaymentResult, bool, error) {
	debt, err := findDebtActive(ctx, tx, userID, debtID)
	if err != nil {
		return RepaymentResult{}, false, err
	}
	transaction, err := findTx(ctx, tx, userID, repayment.TxID)
	if err != nil {
		return RepaymentResult{}, false, err
	}
	return RepaymentResult{Debt: debt, Repayment: repayment, Tx: transaction}, false, nil
}

func findDebtActive(ctx context.Context, tx pgx.Tx, userID, debtID string) (Debt, error) {
	var debt Debt
	err := scanDebt(tx.QueryRow(ctx, `
		SELECT `+debtColumns+`
		FROM debts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, debtID, userID), &debt)
	if errors.Is(err, pgx.ErrNoRows) {
		return Debt{}, ErrNotFound
	}
	if err != nil {
		return Debt{}, err
	}
	return debt, nil
}

func findRepayment(ctx context.Context, tx pgx.Tx, operationID string) (Repayment, bool, error) {
	var repayment Repayment
	err := scanRepayment(tx.QueryRow(ctx, `
		SELECT `+repaymentColumns+`
		FROM debt_repayments
		WHERE operation_id = $1::uuid
	`, operationID), &repayment)
	if errors.Is(err, pgx.ErrNoRows) {
		return Repayment{}, false, nil
	}
	if err != nil {
		return Repayment{}, false, err
	}
	return repayment, true, nil
}

func findTx(ctx context.Context, tx pgx.Tx, userID, txID string) (transactions.Transaction, error) {
	var transaction transactions.Transaction
	err := scanTx(tx.QueryRow(ctx, `
		SELECT `+txColumns+`
		FROM tx
		WHERE id = $1::uuid AND user_id = $2::uuid
	`, txID, userID), &transaction)
	if errors.Is(err, pgx.ErrNoRows) {
		return transactions.Transaction{}, ErrNotFound
	}
	if err != nil {
		return transactions.Transaction{}, err
	}
	return transaction, nil
}

func normalizeDirection(value string) (string, error) {
	normalized := strings.ToLower(strings.TrimSpace(value))
	switch normalized {
	case "i_owe", "owed_to_me":
		return normalized, nil
	default:
		return "", fmt.Errorf("%w: direction must be i_owe or owed_to_me", ErrValidation)
	}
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

var uuidNamespace = [16]byte{
	0x6b, 0xa7, 0xb8, 0x10,
	0x9d, 0xad,
	0x11, 0xd1,
	0x80, 0xb4,
	0x00, 0xc0, 0x4f, 0xd4, 0x30, 0xc8,
}

func uuidv5(name string) string {
	hash := sha1.New()
	_, _ = hash.Write(uuidNamespace[:])
	_, _ = hash.Write([]byte(name))
	sum := hash.Sum(nil)

	var bytes [16]byte
	copy(bytes[:], sum[:16])
	bytes[6] = (bytes[6] & 0x0f) | 0x50
	bytes[8] = (bytes[8] & 0x3f) | 0x80
	return formatUUID(bytes)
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

func formatUUID(bytes [16]byte) string {
	const hex = "0123456789abcdef"
	output := make([]byte, 36)
	index := 0
	for i := 0; i < 16; i++ {
		if i == 4 || i == 6 || i == 8 || i == 10 {
			output[index] = '-'
			index++
		}
		output[index] = hex[bytes[i]>>4]
		output[index+1] = hex[bytes[i]&0x0f]
		index += 2
	}
	return string(output)
}
