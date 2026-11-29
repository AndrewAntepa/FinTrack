package recurring

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"
)

var (
	ErrNotFound        = errors.New("recurring transaction not found")
	ErrAccountNotFound = errors.New("account not found")
	ErrValidation      = errors.New("validation error")
)

type RecurringTx struct {
	ID           string    `json:"id"`
	Type         string    `json:"type"`
	AmountMinor  int64     `json:"amount_minor"`
	Category     string    `json:"category"`
	AccountID    string    `json:"account_id"`
	Frequency    string    `json:"frequency"`
	StartOn      string    `json:"start_on"`
	EndOn        *string   `json:"end_on"`
	NextRunOn    string    `json:"next_run_on"`
	LastRunOn    *string   `json:"last_run_on"`
	IsActive     bool      `json:"is_active"`
	Note         *string   `json:"note"`
	SpendingType *string   `json:"spending_type"`
	CreatedAt    time.Time `json:"created_at"`
	UpdatedAt    time.Time `json:"updated_at"`
	Revision     int64     `json:"revision"`
}

type CreateInput struct {
	Type         string
	AmountMinor  int64
	Category     string
	AccountID    string
	Frequency    string
	StartOn      string
	EndOn        *string
	Note         *string
	SpendingType *string
}

type PatchInput struct {
	AmountMinor  *int64
	Category     *string
	AccountID    *string
	Frequency    *string
	StartOn      *string
	EndOn        *string
	IsActive     *bool
	Note         *string
	SpendingType *string
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const recurringColumns = `
	id::text,
	type,
	amount_minor,
	category,
	account_id::text,
	frequency,
	start_on,
	end_on,
	next_run_on,
	last_run_on,
	is_active,
	note,
	spending_type,
	created_at,
	updated_at,
	revision
`

func scanRecurring(row interface{ Scan(...any) error }, item *RecurringTx) error {
	var (
		startOn   time.Time
		endOn     pgtype.Date
		nextRunOn time.Time
		lastRunOn pgtype.Date
	)
	if err := row.Scan(
		&item.ID,
		&item.Type,
		&item.AmountMinor,
		&item.Category,
		&item.AccountID,
		&item.Frequency,
		&startOn,
		&endOn,
		&nextRunOn,
		&lastRunOn,
		&item.IsActive,
		&item.Note,
		&item.SpendingType,
		&item.CreatedAt,
		&item.UpdatedAt,
		&item.Revision,
	); err != nil {
		return err
	}
	item.StartOn = startOn.Format("2006-01-02")
	item.NextRunOn = nextRunOn.Format("2006-01-02")
	if endOn.Valid {
		value := endOn.Time.Format("2006-01-02")
		item.EndOn = &value
	}
	if lastRunOn.Valid {
		value := lastRunOn.Time.Format("2006-01-02")
		item.LastRunOn = &value
	}
	return nil
}

func (s *Service) List(ctx context.Context, userID, activeFilter string) ([]RecurringTx, error) {
	query := `
		SELECT ` + recurringColumns + `
		FROM recurring_tx
		WHERE user_id = $1::uuid AND deleted_at IS NULL
	`
	args := []any{userID}

	if strings.TrimSpace(activeFilter) != "" {
		active, err := normalizeBoolFilter(activeFilter)
		if err != nil {
			return nil, err
		}
		query += " AND is_active = $2"
		args = append(args, active)
	}
	query += " ORDER BY created_at DESC"

	rows, err := s.pool.Query(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]RecurringTx, 0)
	for rows.Next() {
		var item RecurringTx
		if err := scanRecurring(rows, &item); err != nil {
			return nil, err
		}
		items = append(items, item)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Get(ctx context.Context, userID, recurringID string) (RecurringTx, error) {
	if !isUUID(recurringID) {
		return RecurringTx{}, ErrNotFound
	}

	var item RecurringTx
	err := scanRecurring(s.pool.QueryRow(ctx, `
		SELECT `+recurringColumns+`
		FROM recurring_tx
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, recurringID, userID), &item)
	if errors.Is(err, pgx.ErrNoRows) {
		return RecurringTx{}, ErrNotFound
	}
	if err != nil {
		return RecurringTx{}, err
	}
	return item, nil
}

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (RecurringTx, error) {
	transactionType, err := normalizeType(input.Type)
	if err != nil {
		return RecurringTx{}, err
	}
	if input.AmountMinor <= 0 {
		return RecurringTx{}, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
	}
	category := strings.TrimSpace(input.Category)
	if category == "" {
		return RecurringTx{}, fmt.Errorf("%w: category is required", ErrValidation)
	}
	if !isUUID(input.AccountID) {
		return RecurringTx{}, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
	}
	frequency, err := normalizeFrequency(input.Frequency)
	if err != nil {
		return RecurringTx{}, err
	}
	startOn, err := normalizeDate(input.StartOn)
	if err != nil {
		return RecurringTx{}, err
	}
	endOn, err := normalizeOptionalDate(input.EndOn)
	if err != nil {
		return RecurringTx{}, err
	}
	if endOn != nil && *endOn < startOn {
		return RecurringTx{}, fmt.Errorf("%w: end_on must not be before start_on", ErrValidation)
	}
	spendingType, err := normalizeOptionalSpendingType(input.SpendingType)
	if err != nil {
		return RecurringTx{}, err
	}
	note := normalizeOptionalString(input.Note)

	if err := s.ensureAccount(ctx, userID, input.AccountID); err != nil {
		return RecurringTx{}, err
	}

	var item RecurringTx
	err = scanRecurring(s.pool.QueryRow(ctx, `
		INSERT INTO recurring_tx (
			user_id, type, amount_minor, category, account_id, frequency,
			start_on, end_on, next_run_on, is_active, note, spending_type
		)
		VALUES (
			$1::uuid, $2, $3, $4, $5::uuid, $6,
			$7::date, $8::date, $7::date, true, $9, $10
		)
		RETURNING `+recurringColumns+`
	`, userID, transactionType, input.AmountMinor, category, input.AccountID, frequency,
		startOn, endOn, note, spendingType), &item)
	if err != nil {
		return RecurringTx{}, err
	}
	return item, nil
}

func (s *Service) Patch(ctx context.Context, userID, recurringID string, input PatchInput) (RecurringTx, error) {
	if !isUUID(recurringID) {
		return RecurringTx{}, ErrNotFound
	}

	current, err := s.Get(ctx, userID, recurringID)
	if err != nil {
		return RecurringTx{}, err
	}

	sets := make([]string, 0, 10)
	args := make([]any, 0, 12)
	argIndex := 1

	if input.AmountMinor != nil {
		if *input.AmountMinor <= 0 {
			return RecurringTx{}, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("amount_minor = $%d", argIndex))
		args = append(args, *input.AmountMinor)
		argIndex++
	}
	if input.Category != nil {
		value := strings.TrimSpace(*input.Category)
		if value == "" {
			return RecurringTx{}, fmt.Errorf("%w: category cannot be empty", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("category = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.AccountID != nil {
		if !isUUID(*input.AccountID) {
			return RecurringTx{}, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
		}
		if err := s.ensureAccount(ctx, userID, *input.AccountID); err != nil {
			return RecurringTx{}, err
		}
		sets = append(sets, fmt.Sprintf("account_id = $%d::uuid", argIndex))
		args = append(args, *input.AccountID)
		argIndex++
	}
	if input.Frequency != nil {
		value, err := normalizeFrequency(*input.Frequency)
		if err != nil {
			return RecurringTx{}, err
		}
		sets = append(sets, fmt.Sprintf("frequency = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.StartOn != nil {
		value, err := normalizeDate(*input.StartOn)
		if err != nil {
			return RecurringTx{}, err
		}
		sets = append(sets, fmt.Sprintf("start_on = $%d::date", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.EndOn != nil {
		value, err := normalizeOptionalDate(input.EndOn)
		if err != nil {
			return RecurringTx{}, err
		}
		sets = append(sets, fmt.Sprintf("end_on = $%d::date", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.IsActive != nil {
		sets = append(sets, fmt.Sprintf("is_active = $%d", argIndex))
		args = append(args, *input.IsActive)
		argIndex++
	}
	if input.Note != nil {
		value := normalizeOptionalString(input.Note)
		sets = append(sets, fmt.Sprintf("note = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.SpendingType != nil {
		value, err := normalizeOptionalSpendingType(input.SpendingType)
		if err != nil {
			return RecurringTx{}, err
		}
		sets = append(sets, fmt.Sprintf("spending_type = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}

	startOn := current.StartOn
	if input.StartOn != nil {
		startOn = *input.StartOn
	}
	normalizedStartOn, err := normalizeDate(startOn)
	if err != nil {
		return RecurringTx{}, err
	}

	if endOn := current.EndOn; endOn != nil || input.EndOn != nil {
		effectiveEnd := endOn
		if input.EndOn != nil {
			effectiveEnd, err = normalizeOptionalDate(input.EndOn)
			if err != nil {
				return RecurringTx{}, err
			}
		}
		if effectiveEnd != nil && *effectiveEnd < normalizedStartOn {
			return RecurringTx{}, fmt.Errorf("%w: end_on must not be before start_on", ErrValidation)
		}
	}

	if input.Frequency != nil || input.StartOn != nil {
		if current.NextRunOn < normalizedStartOn {
			sets = append(sets, fmt.Sprintf("next_run_on = $%d::date", argIndex))
			args = append(args, normalizedStartOn)
			argIndex++
		}
	}

	if len(sets) == 0 {
		return current, nil
	}

	sets = append(sets, "updated_at = now()", "revision = revision + 1")
	args = append(args, recurringID, userID)

	query := `
		UPDATE recurring_tx
		SET ` + strings.Join(sets, ", ") + `
		WHERE id = $` + fmt.Sprintf("%d", argIndex) + `::uuid
		  AND user_id = $` + fmt.Sprintf("%d", argIndex+1) + `::uuid
		  AND deleted_at IS NULL
		RETURNING ` + recurringColumns

	var item RecurringTx
	err = scanRecurring(s.pool.QueryRow(ctx, query, args...), &item)
	if errors.Is(err, pgx.ErrNoRows) {
		return RecurringTx{}, ErrNotFound
	}
	if err != nil {
		return RecurringTx{}, err
	}
	return item, nil
}

func (s *Service) Delete(ctx context.Context, userID, recurringID string) error {
	if !isUUID(recurringID) {
		return ErrNotFound
	}

	tag, err := s.pool.Exec(ctx, `
		UPDATE recurring_tx
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, recurringID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrNotFound
	}
	return nil
}

func (s *Service) ensureAccount(ctx context.Context, userID, accountID string) error {
	var exists bool
	err := s.pool.QueryRow(ctx, `
		SELECT true
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, accountID, userID).Scan(&exists)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrAccountNotFound
	}
	if err != nil {
		return err
	}
	return nil
}

func normalizeType(value string) (string, error) {
	normalized := strings.ToLower(strings.TrimSpace(value))
	switch normalized {
	case "expense", "income":
		return normalized, nil
	default:
		return "", fmt.Errorf("%w: type must be expense or income", ErrValidation)
	}
}

func normalizeFrequency(value string) (string, error) {
	normalized := strings.ToLower(strings.TrimSpace(value))
	switch normalized {
	case "daily", "weekly", "monthly", "yearly":
		return normalized, nil
	default:
		return "", fmt.Errorf("%w: frequency must be daily, weekly, monthly, or yearly", ErrValidation)
	}
}

func normalizeOptionalSpendingType(value *string) (*string, error) {
	if value == nil {
		return nil, nil
	}
	trimmed := strings.ToLower(strings.TrimSpace(*value))
	if trimmed == "" {
		return nil, nil
	}
	switch trimmed {
	case "necessary", "wants", "impulsive", "regular":
		return &trimmed, nil
	default:
		return nil, fmt.Errorf("%w: spending_type must be necessary, wants, impulsive, or regular", ErrValidation)
	}
}

func normalizeBoolFilter(value string) (bool, error) {
	switch strings.ToLower(strings.TrimSpace(value)) {
	case "true":
		return true, nil
	case "false":
		return false, nil
	default:
		return false, fmt.Errorf("%w: is_active must be true or false", ErrValidation)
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
