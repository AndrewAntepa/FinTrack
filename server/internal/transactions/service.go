package transactions

import (
	"context"
	"crypto/rand"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

var (
	ErrNotFound          = errors.New("transaction not found")
	ErrAccountNotFound   = errors.New("account not found")
	ErrValidation        = errors.New("validation error")
	ErrUnsupportedType   = errors.New("unsupported transaction type")
	ErrOperationConflict = errors.New("operation conflict")
	ErrRevisionConflict  = errors.New("transaction revision conflict")
)

type Transaction struct {
	ID                    string    `json:"id"`
	Type                  string    `json:"type"`
	AmountMinor           int64     `json:"amount_minor"`
	AccountID             string    `json:"account_id"`
	TargetAccountID       *string   `json:"target_account_id"`
	OpGroupID             *string   `json:"op_group_id"`
	Category              string    `json:"category"`
	Note                  *string   `json:"note"`
	OccurredOn            string    `json:"occurred_on"`
	SpendingType          *string   `json:"spending_type"`
	IsRecurring           bool      `json:"is_recurring"`
	ReversesTransactionID *string   `json:"reverses_transaction_id"`
	OperationID           string    `json:"operation_id"`
	CreatedAt             time.Time `json:"created_at"`
	UpdatedAt             time.Time `json:"updated_at"`
	Revision              int64     `json:"revision"`
}

type CreateInput struct {
	Type         string
	AmountMinor  int64
	AccountID    string
	Category     string
	Note         *string
	OccurredOn   string
	SpendingType *string
	OperationID  string
}

// UpdateInput contains optional fields for PATCH /transactions/{id} and sync
// action=update. A nil pointer means "keep the current value".
type UpdateInput struct {
	AmountMinor  *int64
	Category     *string
	AccountID    *string
	OccurredOn   *string
	Type         *string
	Note         *string
	SpendingType *string
	BaseRevision *int64
}

type ListFilter struct {
	From      string
	To        string
	AccountID string
	Type      string
	Limit     int
	Offset    int
}

type VoidResult struct {
	Original   Transaction
	Reversal   Transaction
	WasCreated bool
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const txColumns = `
	id::text,
	type,
	amount_minor,
	account_id::text,
	target_account_id::text,
	op_group_id::text,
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

func scanTransaction(row interface{ Scan(...any) error }, transaction *Transaction) error {
	var occurredOn time.Time
	if err := row.Scan(
		&transaction.ID,
		&transaction.Type,
		&transaction.AmountMinor,
		&transaction.AccountID,
		&transaction.TargetAccountID,
		&transaction.OpGroupID,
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

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (Transaction, bool, error) {
	transactionType := strings.ToLower(strings.TrimSpace(input.Type))
	if transactionType != "expense" && transactionType != "income" {
		return Transaction{}, false, ErrUnsupportedType
	}
	if input.AmountMinor <= 0 {
		return Transaction{}, false, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
	}
	if !isUUID(input.AccountID) {
		return Transaction{}, false, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
	}
	if !isUUID(input.OperationID) {
		return Transaction{}, false, fmt.Errorf("%w: operation_id must be a UUID", ErrValidation)
	}
	category := strings.TrimSpace(input.Category)
	if category == "" {
		return Transaction{}, false, fmt.Errorf("%w: category is required", ErrValidation)
	}
	occurredOn, err := normalizeDate(input.OccurredOn)
	if err != nil {
		return Transaction{}, false, err
	}
	spendingType, err := normalizeSpendingType(input.SpendingType)
	if err != nil {
		return Transaction{}, false, err
	}
	note := normalizeOptionalString(input.Note)

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return Transaction{}, false, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	existing, exists, err := findByIdempotencyKey(ctx, tx, input.OperationID, userID)
	if err != nil {
		return Transaction{}, false, err
	}
	if exists {
		return existing, false, nil
	}

	var accountBalance int64
	err = tx.QueryRow(ctx, `
		SELECT balance_minor
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, input.AccountID, userID).Scan(&accountBalance)
	if errors.Is(err, pgx.ErrNoRows) {
		return Transaction{}, false, ErrAccountNotFound
	}
	if err != nil {
		return Transaction{}, false, err
	}

	var created Transaction
	err = scanTransaction(tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, type, amount_minor, category, note,
			occurred_on, spending_type, operation_id
		)
		VALUES ($1::uuid, $2::uuid, $3, $4, $5, $6, $7::date, $8, $9::uuid)
		ON CONFLICT (operation_id) DO NOTHING
		RETURNING `+txColumns+`
	`, userID, input.AccountID, transactionType, input.AmountMinor, category, note,
		occurredOn, spendingType, input.OperationID), &created)

	if errors.Is(err, pgx.ErrNoRows) {
		existing, exists, err := findByIdempotencyKey(ctx, tx, input.OperationID, userID)
		if err != nil {
			return Transaction{}, false, err
		}
		if exists {
			return existing, false, nil
		}
		return Transaction{}, false, ErrOperationConflict
	}
	if err != nil {
		return Transaction{}, false, err
	}

	delta := balanceDelta(transactionType, input.AmountMinor)
	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid AND deleted_at IS NULL
	`, delta, input.AccountID, userID)
	if err != nil {
		return Transaction{}, false, err
	}
	if tag.RowsAffected() != 1 {
		return Transaction{}, false, ErrAccountNotFound
	}

	if err := tx.Commit(ctx); err != nil {
		return Transaction{}, false, err
	}
	return created, true, nil
}

func (s *Service) List(ctx context.Context, userID string, filter ListFilter) ([]Transaction, error) {
	query := `
		SELECT ` + txColumns + `
		FROM tx
		WHERE user_id = $1::uuid AND deleted_at IS NULL
	`
	args := []any{userID}
	argIndex := 2

	if strings.TrimSpace(filter.From) != "" {
		from, err := normalizeDate(filter.From)
		if err != nil {
			return nil, err
		}
		query += fmt.Sprintf(" AND occurred_on >= $%d::date", argIndex)
		args = append(args, from)
		argIndex++
	}
	if strings.TrimSpace(filter.To) != "" {
		to, err := normalizeDate(filter.To)
		if err != nil {
			return nil, err
		}
		query += fmt.Sprintf(" AND occurred_on <= $%d::date", argIndex)
		args = append(args, to)
		argIndex++
	}
	if strings.TrimSpace(filter.AccountID) != "" {
		if !isUUID(filter.AccountID) {
			return nil, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
		}
		query += fmt.Sprintf(" AND account_id = $%d::uuid", argIndex)
		args = append(args, filter.AccountID)
		argIndex++
	}
	if strings.TrimSpace(filter.Type) != "" {
		transactionType := strings.ToLower(strings.TrimSpace(filter.Type))
		if transactionType != "expense" && transactionType != "income" {
			return nil, ErrUnsupportedType
		}
		query += fmt.Sprintf(" AND type = $%d", argIndex)
		args = append(args, transactionType)
		argIndex++
	}

	limit := filter.Limit
	if limit <= 0 {
		limit = 50
	}
	if limit > 200 {
		limit = 200
	}
	offset := filter.Offset
	if offset < 0 {
		offset = 0
	}

	query += fmt.Sprintf(" ORDER BY occurred_on DESC, created_at DESC LIMIT $%d OFFSET $%d", argIndex, argIndex+1)
	args = append(args, limit, offset)

	rows, err := s.pool.Query(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Transaction, 0)
	for rows.Next() {
		var transaction Transaction
		if err := scanTransaction(rows, &transaction); err != nil {
			return nil, err
		}
		items = append(items, transaction)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Get(ctx context.Context, userID, transactionID string) (Transaction, error) {
	if !isUUID(transactionID) {
		return Transaction{}, ErrNotFound
	}

	var transaction Transaction
	err := scanTransaction(s.pool.QueryRow(ctx, `
		SELECT `+txColumns+`
		FROM tx
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, transactionID, userID), &transaction)
	if errors.Is(err, pgx.ErrNoRows) {
		return Transaction{}, ErrNotFound
	}
	if err != nil {
		return Transaction{}, err
	}
	return transaction, nil
}

func (s *Service) PatchNote(ctx context.Context, userID, transactionID string, note *string) (Transaction, error) {
	if !isUUID(transactionID) {
		return Transaction{}, ErrNotFound
	}
	if note == nil {
		return s.Get(ctx, userID, transactionID)
	}

	value := strings.TrimSpace(*note)
	var storedNote *string
	if value != "" {
		storedNote = &value
	}

	var transaction Transaction
	err := scanTransaction(s.pool.QueryRow(ctx, `
		UPDATE tx
		SET note = $1, updated_at = now(), revision = revision + 1
		WHERE id = $2::uuid AND user_id = $3::uuid AND deleted_at IS NULL
		RETURNING `+txColumns+`
	`, storedNote, transactionID, userID), &transaction)
	if errors.Is(err, pgx.ErrNoRows) {
		return Transaction{}, ErrNotFound
	}
	if err != nil {
		return Transaction{}, err
	}
	return transaction, nil
}

// Update edits a simple expense/income transaction and re-applies its balance
// effect atomically. Composite operations are immutable.
func (s *Service) Update(ctx context.Context, userID, transactionID string, input UpdateInput) (Transaction, error) {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return Transaction{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	updated, err := UpdateTx(ctx, tx, userID, transactionID, input)
	if err != nil {
		return Transaction{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return Transaction{}, err
	}
	return updated, nil
}

// UpdateTx performs Update inside a caller-provided transaction. It is used by
// both the HTTP PATCH handler and sync push so the operation stays atomic.
func UpdateTx(ctx context.Context, tx pgx.Tx, userID, transactionID string, input UpdateInput) (Transaction, error) {
	if !isUUID(transactionID) {
		return Transaction{}, ErrNotFound
	}

	var original Transaction
	err := scanTransaction(tx.QueryRow(ctx, `
		SELECT `+txColumns+`
		FROM tx
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, transactionID, userID), &original)
	if errors.Is(err, pgx.ErrNoRows) {
		return Transaction{}, ErrNotFound
	}
	if err != nil {
		return Transaction{}, err
	}
	if original.Type != "expense" && original.Type != "income" {
		return Transaction{}, ErrUnsupportedType
	}
	if input.BaseRevision != nil && *input.BaseRevision != original.Revision {
		return Transaction{}, ErrRevisionConflict
	}

	hasChanges := input.AmountMinor != nil || input.Category != nil ||
		input.AccountID != nil || input.OccurredOn != nil || input.Type != nil ||
		input.Note != nil || input.SpendingType != nil
	if !hasChanges {
		return original, nil
	}

	newType := original.Type
	if input.Type != nil {
		newType = strings.ToLower(strings.TrimSpace(*input.Type))
		if newType != "expense" && newType != "income" {
			return Transaction{}, ErrUnsupportedType
		}
	}

	newAmount := original.AmountMinor
	if input.AmountMinor != nil {
		if *input.AmountMinor <= 0 {
			return Transaction{}, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
		}
		newAmount = *input.AmountMinor
	}

	newAccountID := original.AccountID
	if input.AccountID != nil {
		newAccountID = strings.TrimSpace(*input.AccountID)
		if !isUUID(newAccountID) {
			return Transaction{}, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
		}
	}

	newCategory := original.Category
	if input.Category != nil {
		newCategory = strings.TrimSpace(*input.Category)
		if newCategory == "" {
			return Transaction{}, fmt.Errorf("%w: category is required", ErrValidation)
		}
	}

	newOccurredOn := original.OccurredOn
	if input.OccurredOn != nil {
		newOccurredOn, err = normalizeDate(*input.OccurredOn)
		if err != nil {
			return Transaction{}, err
		}
	}

	newNote := original.Note
	if input.Note != nil {
		newNote = normalizeOptionalString(input.Note)
	}

	newSpendingType := original.SpendingType
	if input.SpendingType != nil {
		newSpendingType, err = normalizeSpendingType(input.SpendingType)
		if err != nil {
			return Transaction{}, err
		}
	}

	if err := ensureAccount(ctx, tx, userID, original.AccountID); err != nil {
		return Transaction{}, err
	}
	if newAccountID != original.AccountID {
		if err := ensureAccount(ctx, tx, userID, newAccountID); err != nil {
			return Transaction{}, err
		}
	}

	oldDelta := balanceDelta(original.Type, original.AmountMinor)
	newDelta := balanceDelta(newType, newAmount)

	if newAccountID == original.AccountID {
		if delta := newDelta - oldDelta; delta != 0 {
			if err := adjustAccountBalance(ctx, tx, userID, original.AccountID, delta); err != nil {
				return Transaction{}, err
			}
		}
	} else {
		if err := adjustAccountBalance(ctx, tx, userID, original.AccountID, -oldDelta); err != nil {
			return Transaction{}, err
		}
		if err := adjustAccountBalance(ctx, tx, userID, newAccountID, newDelta); err != nil {
			return Transaction{}, err
		}
	}

	var updated Transaction
	err = scanTransaction(tx.QueryRow(ctx, `
		UPDATE tx
		SET type = $1,
		    amount_minor = $2,
		    account_id = $3::uuid,
		    category = $4,
		    note = $5,
		    occurred_on = $6::date,
		    spending_type = $7,
		    updated_at = now(),
		    revision = revision + 1
		WHERE id = $8::uuid AND user_id = $9::uuid AND deleted_at IS NULL
		RETURNING `+txColumns+`
	`, newType, newAmount, newAccountID, newCategory, newNote, newOccurredOn,
		newSpendingType, transactionID, userID), &updated)
	if errors.Is(err, pgx.ErrNoRows) {
		return Transaction{}, ErrNotFound
	}
	if err != nil {
		return Transaction{}, err
	}
	return updated, nil
}

func ensureAccount(ctx context.Context, tx pgx.Tx, userID, accountID string) error {
	var exists bool
	if err := tx.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1 FROM accounts
			WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		)
	`, accountID, userID).Scan(&exists); err != nil {
		return err
	}
	if !exists {
		return ErrAccountNotFound
	}
	return nil
}

func adjustAccountBalance(ctx context.Context, tx pgx.Tx, userID, accountID string, delta int64) error {
	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid AND deleted_at IS NULL
	`, delta, accountID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrAccountNotFound
	}
	return nil
}

func (s *Service) Delete(ctx context.Context, userID, transactionID string) error {
	if !isUUID(transactionID) {
		return ErrNotFound
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	var original Transaction
	err = scanTransaction(tx.QueryRow(ctx, `
		SELECT `+txColumns+`
		FROM tx
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, transactionID, userID), &original)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrNotFound
	}
	if err != nil {
		return err
	}
	if original.Type != "expense" && original.Type != "income" {
		return ErrUnsupportedType
	}

	delta := -balanceDelta(original.Type, original.AmountMinor)
	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid
	`, delta, original.AccountID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrAccountNotFound
	}

	tag, err = tx.Exec(ctx, `
		UPDATE tx
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, transactionID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrNotFound
	}

	return tx.Commit(ctx)
}

func (s *Service) Void(ctx context.Context, userID, transactionID, operationID string) (VoidResult, error) {
	if !isUUID(transactionID) {
		return VoidResult{}, ErrNotFound
	}
	if !isUUID(operationID) {
		return VoidResult{}, fmt.Errorf("%w: operation_id must be a UUID", ErrValidation)
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return VoidResult{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	existing, exists, err := findByIdempotencyKey(ctx, tx, operationID, userID)
	if err != nil {
		return VoidResult{}, err
	}
	if exists {
		if existing.ReversesTransactionID == nil || *existing.ReversesTransactionID != transactionID {
			return VoidResult{}, ErrOperationConflict
		}
		original, err := findTransactionAny(ctx, tx, userID, transactionID)
		if err != nil {
			return VoidResult{}, err
		}
		return VoidResult{Original: original, Reversal: existing, WasCreated: false}, nil
	}

	var original Transaction
	err = scanTransaction(tx.QueryRow(ctx, `
		SELECT `+txColumns+`
		FROM tx
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, transactionID, userID), &original)
	if errors.Is(err, pgx.ErrNoRows) {
		return VoidResult{}, ErrNotFound
	}
	if err != nil {
		return VoidResult{}, err
	}
	if original.Type != "expense" && original.Type != "income" {
		return VoidResult{}, ErrUnsupportedType
	}

	reversalType := oppositeType(original.Type)
	opGroupID, err := newUUIDv7()
	if err != nil {
		return VoidResult{}, err
	}

	var reversal Transaction
	err = scanTransaction(tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, type, amount_minor, category, note,
			occurred_on, spending_type, is_recurring, op_group_id,
			operation_id, reverses_transaction_id
		)
		VALUES (
			$1::uuid, $2::uuid, $3, $4, $5, $6,
			$7::date, $8, false, $9::uuid,
			$10::uuid, $11::uuid
		)
		ON CONFLICT (operation_id) DO NOTHING
		RETURNING `+txColumns+`
	`, userID, original.AccountID, reversalType, original.AmountMinor, original.Category,
		original.Note, time.Now().UTC().Format("2006-01-02"), original.SpendingType,
		opGroupID, operationID, transactionID), &reversal)

	if errors.Is(err, pgx.ErrNoRows) {
		existing, exists, err := findByIdempotencyKey(ctx, tx, operationID, userID)
		if err != nil {
			return VoidResult{}, err
		}
		if !exists || existing.ReversesTransactionID == nil || *existing.ReversesTransactionID != transactionID {
			return VoidResult{}, ErrOperationConflict
		}
		existingOriginal, err := findTransactionAny(ctx, tx, userID, transactionID)
		if err != nil {
			return VoidResult{}, err
		}
		return VoidResult{Original: existingOriginal, Reversal: existing, WasCreated: false}, nil
	}
	if err != nil {
		return VoidResult{}, err
	}

	delta := balanceDelta(reversalType, original.AmountMinor)
	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid
	`, delta, original.AccountID, userID)
	if err != nil {
		return VoidResult{}, err
	}
	if tag.RowsAffected() != 1 {
		return VoidResult{}, ErrAccountNotFound
	}

	tag, err = tx.Exec(ctx, `
		UPDATE tx
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, transactionID, userID)
	if err != nil {
		return VoidResult{}, err
	}
	if tag.RowsAffected() != 1 {
		return VoidResult{}, ErrNotFound
	}

	updatedOriginal, err := findTransactionAny(ctx, tx, userID, transactionID)
	if err != nil {
		return VoidResult{}, err
	}

	if err := tx.Commit(ctx); err != nil {
		return VoidResult{}, err
	}
	return VoidResult{Original: updatedOriginal, Reversal: reversal, WasCreated: true}, nil
}

func findByIdempotencyKey(ctx context.Context, tx pgx.Tx, operationID, userID string) (Transaction, bool, error) {
	var existingUserID string
	err := tx.QueryRow(ctx, `
		SELECT user_id::text
		FROM tx
		WHERE operation_id = $1::uuid
	`, operationID).Scan(&existingUserID)
	if errors.Is(err, pgx.ErrNoRows) {
		return Transaction{}, false, nil
	}
	if err != nil {
		return Transaction{}, false, err
	}
	if existingUserID != userID {
		return Transaction{}, false, ErrOperationConflict
	}

	var transaction Transaction
	err = scanTransaction(tx.QueryRow(ctx, `
		SELECT `+txColumns+`
		FROM tx
		WHERE operation_id = $1::uuid
	`, operationID), &transaction)
	if err != nil {
		return Transaction{}, false, err
	}
	return transaction, true, nil
}

func findTransactionAny(ctx context.Context, tx pgx.Tx, userID, transactionID string) (Transaction, error) {
	var transaction Transaction
	err := scanTransaction(tx.QueryRow(ctx, `
		SELECT `+txColumns+`
		FROM tx
		WHERE id = $1::uuid AND user_id = $2::uuid
	`, transactionID, userID), &transaction)
	if errors.Is(err, pgx.ErrNoRows) {
		return Transaction{}, ErrNotFound
	}
	if err != nil {
		return Transaction{}, err
	}
	return transaction, nil
}

func normalizeDate(value string) (string, error) {
	parsed, err := time.Parse("2006-01-02", strings.TrimSpace(value))
	if err != nil {
		return "", fmt.Errorf("%w: occurred_on must be YYYY-MM-DD", ErrValidation)
	}
	return parsed.Format("2006-01-02"), nil
}

func normalizeSpendingType(value *string) (*string, error) {
	if value == nil {
		return nil, nil
	}
	normalized := strings.ToLower(strings.TrimSpace(*value))
	if normalized == "" {
		return nil, nil
	}
	switch normalized {
	case "necessary", "wants", "impulsive", "regular":
		return &normalized, nil
	default:
		return nil, fmt.Errorf("%w: invalid spending_type", ErrValidation)
	}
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

func balanceDelta(transactionType string, amountMinor int64) int64 {
	if transactionType == "expense" {
		return -amountMinor
	}
	return amountMinor
}

func oppositeType(transactionType string) string {
	if transactionType == "expense" {
		return "income"
	}
	return "expense"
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

func newUUIDv7() (string, error) {
	var bytes [16]byte
	millis := uint64(time.Now().UnixMilli())
	bytes[0] = byte(millis >> 40)
	bytes[1] = byte(millis >> 32)
	bytes[2] = byte(millis >> 24)
	bytes[3] = byte(millis >> 16)
	bytes[4] = byte(millis >> 8)
	bytes[5] = byte(millis)

	if _, err := rand.Read(bytes[6:]); err != nil {
		return "", err
	}
	bytes[6] = (bytes[6] & 0x0f) | 0x70
	bytes[8] = (bytes[8] & 0x3f) | 0x80

	return formatUUID(bytes), nil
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
