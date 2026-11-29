package accounts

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
	ErrNotFound          = errors.New("account not found")
	ErrLastAccount       = errors.New("last account")
	ErrValidation        = errors.New("validation error")
	ErrOperationConflict = errors.New("operation conflict")
)

type Account struct {
	ID               string    `json:"id"`
	Name             string    `json:"name"`
	Type             string    `json:"type"`
	BalanceMinor     int64     `json:"balance_minor"`
	CreditLimitMinor *int64    `json:"credit_limit_minor"`
	Description      *string   `json:"description"`
	Color            *string   `json:"color"`
	SortOrder        int32     `json:"sort_order"`
	CreatedAt        time.Time `json:"created_at"`
	UpdatedAt        time.Time `json:"updated_at"`
	Revision         int64     `json:"revision"`
}

type Adjustment struct {
	ID          string    `json:"id"`
	AccountID   string    `json:"account_id"`
	OperationID string    `json:"operation_id"`
	AmountMinor int64     `json:"amount_minor"`
	Reason      string    `json:"reason"`
	CreatedAt   time.Time `json:"created_at"`
}

type CreateInput struct {
	Name                string
	Type                string
	Description         *string
	Color               *string
	SortOrder           int32
	CreditLimitMinor    *int64
	InitialBalanceMinor int64
}

type PatchInput struct {
	Name             *string
	Description      *string
	Color            *string
	SortOrder        *int32
	CreditLimitMinor *int64
}

type AdjustmentInput struct {
	AmountMinor int64
	Reason      string
	OperationID string
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const accountColumns = `
	id::text,
	name,
	type,
	balance_minor,
	credit_limit_minor,
	description,
	color,
	sort_order,
	created_at,
	updated_at,
	revision
`

const adjustmentColumns = `
	id::text,
	account_id::text,
	operation_id::text,
	amount_minor,
	reason,
	created_at
`

func scanAccount(row interface{ Scan(...any) error }, account *Account) error {
	return row.Scan(
		&account.ID,
		&account.Name,
		&account.Type,
		&account.BalanceMinor,
		&account.CreditLimitMinor,
		&account.Description,
		&account.Color,
		&account.SortOrder,
		&account.CreatedAt,
		&account.UpdatedAt,
		&account.Revision,
	)
}

func scanAdjustment(row interface{ Scan(...any) error }, adjustment *Adjustment) error {
	return row.Scan(
		&adjustment.ID,
		&adjustment.AccountID,
		&adjustment.OperationID,
		&adjustment.AmountMinor,
		&adjustment.Reason,
		&adjustment.CreatedAt,
	)
}

func (s *Service) List(ctx context.Context, userID string) ([]Account, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT `+accountColumns+`
		FROM accounts
		WHERE user_id = $1::uuid AND deleted_at IS NULL
		ORDER BY sort_order ASC, created_at ASC
	`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Account, 0)
	for rows.Next() {
		var account Account
		if err := scanAccount(rows, &account); err != nil {
			return nil, err
		}
		items = append(items, account)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Get(ctx context.Context, userID, accountID string) (Account, error) {
	if !isUUID(accountID) {
		return Account{}, ErrNotFound
	}

	var account Account
	err := scanAccount(s.pool.QueryRow(ctx, `
		SELECT `+accountColumns+`
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, accountID, userID), &account)
	if errors.Is(err, pgx.ErrNoRows) {
		return Account{}, ErrNotFound
	}
	if err != nil {
		return Account{}, err
	}
	return account, nil
}

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (Account, error) {
	name := strings.TrimSpace(input.Name)
	accountType := strings.ToLower(strings.TrimSpace(input.Type))
	if name == "" {
		return Account{}, fmt.Errorf("%w: name is required", ErrValidation)
	}
	if !validType(accountType) {
		return Account{}, fmt.Errorf("%w: invalid account type", ErrValidation)
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return Account{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	var account Account
	err = scanAccount(tx.QueryRow(ctx, `
		INSERT INTO accounts (
			user_id, name, type, balance_minor, credit_limit_minor,
			description, color, sort_order
		)
		VALUES ($1::uuid, $2, $3, $4, $5, $6, $7, $8)
		RETURNING `+accountColumns+`
	`, userID, name, accountType, input.InitialBalanceMinor, input.CreditLimitMinor,
		input.Description, input.Color, input.SortOrder), &account)
	if err != nil {
		return Account{}, err
	}

	if input.InitialBalanceMinor != 0 {
		operationID, err := newUUIDv7()
		if err != nil {
			return Account{}, err
		}
		if _, err := tx.Exec(ctx, `
			INSERT INTO balance_adjustments (account_id, operation_id, amount_minor, reason)
			VALUES ($1::uuid, $2::uuid, $3, 'initial')
		`, account.ID, operationID, input.InitialBalanceMinor); err != nil {
			return Account{}, err
		}
	}

	if err := tx.Commit(ctx); err != nil {
		return Account{}, err
	}
	return account, nil
}

func (s *Service) Patch(ctx context.Context, userID, accountID string, input PatchInput) (Account, error) {
	if !isUUID(accountID) {
		return Account{}, ErrNotFound
	}

	sets := make([]string, 0, 6)
	args := make([]any, 0, 8)
	argIndex := 1

	if input.Name != nil {
		name := strings.TrimSpace(*input.Name)
		if name == "" {
			return Account{}, fmt.Errorf("%w: name cannot be empty", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("name = $%d", argIndex))
		args = append(args, name)
		argIndex++
	}
	if input.Description != nil {
		sets = append(sets, fmt.Sprintf("description = $%d", argIndex))
		args = append(args, *input.Description)
		argIndex++
	}
	if input.Color != nil {
		sets = append(sets, fmt.Sprintf("color = $%d", argIndex))
		args = append(args, *input.Color)
		argIndex++
	}
	if input.SortOrder != nil {
		sets = append(sets, fmt.Sprintf("sort_order = $%d", argIndex))
		args = append(args, *input.SortOrder)
		argIndex++
	}
	if input.CreditLimitMinor != nil {
		sets = append(sets, fmt.Sprintf("credit_limit_minor = $%d", argIndex))
		args = append(args, *input.CreditLimitMinor)
		argIndex++
	}

	if len(sets) == 0 {
		return s.Get(ctx, userID, accountID)
	}

	sets = append(sets, "updated_at = now()", "revision = revision + 1")
	args = append(args, accountID, userID)

	query := `
		UPDATE accounts
		SET ` + strings.Join(sets, ", ") + `
		WHERE id = $` + fmt.Sprintf("%d", argIndex) + `::uuid
		  AND user_id = $` + fmt.Sprintf("%d", argIndex+1) + `::uuid
		  AND deleted_at IS NULL
		RETURNING ` + accountColumns

	var account Account
	err := scanAccount(s.pool.QueryRow(ctx, query, args...), &account)
	if errors.Is(err, pgx.ErrNoRows) {
		return Account{}, ErrNotFound
	}
	if err != nil {
		return Account{}, err
	}
	return account, nil
}

func (s *Service) Delete(ctx context.Context, userID, accountID string) error {
	if !isUUID(accountID) {
		return ErrNotFound
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	rows, err := tx.Query(ctx, `
		SELECT id::text
		FROM accounts
		WHERE user_id = $1::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, userID)
	if err != nil {
		return err
	}

	count := 0
	found := false
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			rows.Close()
			return err
		}
		count++
		if id == accountID {
			found = true
		}
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return err
	}
	rows.Close()

	if !found {
		return ErrNotFound
	}
	if count <= 1 {
		return ErrLastAccount
	}

	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, accountID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrNotFound
	}

	return tx.Commit(ctx)
}

func (s *Service) ListAdjustments(ctx context.Context, userID, accountID string) ([]Adjustment, error) {
	if !isUUID(accountID) {
		return nil, ErrNotFound
	}

	var exists bool
	err := s.pool.QueryRow(ctx, `
		SELECT true
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, accountID, userID).Scan(&exists)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}

	rows, err := s.pool.Query(ctx, `
		SELECT `+adjustmentColumns+`
		FROM balance_adjustments
		WHERE account_id = $1::uuid
		ORDER BY created_at ASC, id ASC
	`, accountID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Adjustment, 0)
	for rows.Next() {
		var adjustment Adjustment
		if err := scanAdjustment(rows, &adjustment); err != nil {
			return nil, err
		}
		items = append(items, adjustment)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) CreateAdjustment(ctx context.Context, userID, accountID string, input AdjustmentInput) (Adjustment, bool, error) {
	if !isUUID(accountID) {
		return Adjustment{}, false, ErrNotFound
	}
	if !isUUID(input.OperationID) {
		return Adjustment{}, false, fmt.Errorf("%w: operation_id must be a UUID", ErrValidation)
	}
	reason := strings.TrimSpace(input.Reason)
	if reason == "" {
		return Adjustment{}, false, fmt.Errorf("%w: reason is required", ErrValidation)
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return Adjustment{}, false, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	var exists bool
	err = tx.QueryRow(ctx, `
		SELECT true
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		FOR UPDATE
	`, accountID, userID).Scan(&exists)
	if errors.Is(err, pgx.ErrNoRows) {
		return Adjustment{}, false, ErrNotFound
	}
	if err != nil {
		return Adjustment{}, false, err
	}

	var adjustment Adjustment
	err = scanAdjustment(tx.QueryRow(ctx, `
		INSERT INTO balance_adjustments (account_id, operation_id, amount_minor, reason)
		VALUES ($1::uuid, $2::uuid, $3, $4)
		ON CONFLICT (operation_id) DO NOTHING
		RETURNING `+adjustmentColumns+`
	`, accountID, input.OperationID, input.AmountMinor, reason), &adjustment)

	if errors.Is(err, pgx.ErrNoRows) {
		err = scanAdjustment(tx.QueryRow(ctx, `
			SELECT `+adjustmentColumns+`
			FROM balance_adjustments
			WHERE operation_id = $1::uuid
		`, input.OperationID), &adjustment)
		if err != nil {
			return Adjustment{}, false, err
		}
		if adjustment.AccountID != accountID {
			return Adjustment{}, false, ErrOperationConflict
		}
		return adjustment, false, nil
	}
	if err != nil {
		return Adjustment{}, false, err
	}

	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid AND deleted_at IS NULL
	`, input.AmountMinor, accountID, userID)
	if err != nil {
		return Adjustment{}, false, err
	}
	if tag.RowsAffected() != 1 {
		return Adjustment{}, false, ErrNotFound
	}

	if err := tx.Commit(ctx); err != nil {
		return Adjustment{}, false, err
	}
	return adjustment, true, nil
}

func validType(accountType string) bool {
	switch accountType {
	case "bank", "card", "credit_card", "cash", "savings", "other":
		return true
	default:
		return false
	}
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
