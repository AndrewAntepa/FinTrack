package budgets

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

var (
	ErrNotFound        = errors.New("budget not found")
	ErrAccountNotFound = errors.New("account not found")
	ErrValidation      = errors.New("validation error")
)

type Budget struct {
	ID                      string    `json:"id"`
	Category                string    `json:"category"`
	LimitMinor              int64     `json:"limit_minor"`
	AccountID               *string   `json:"account_id"`
	IsActive                bool      `json:"is_active"`
	WarningThresholdPercent int32     `json:"warning_threshold_percent"`
	CreatedAt               time.Time `json:"created_at"`
	UpdatedAt               time.Time `json:"updated_at"`
	Revision                int64     `json:"revision"`
}

type CreateInput struct {
	Category                string
	LimitMinor              int64
	AccountID               *string
	IsActive                *bool
	WarningThresholdPercent *int32
}

type PatchInput struct {
	Category                *string
	LimitMinor              *int64
	AccountID               *string
	IsActive                *bool
	WarningThresholdPercent *int32
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const budgetColumns = `
	id::text,
	category,
	limit_minor,
	account_id::text,
	is_active,
	warning_threshold_percent,
	created_at,
	updated_at,
	revision
`

func scanBudget(row interface{ Scan(...any) error }, budget *Budget) error {
	return row.Scan(
		&budget.ID,
		&budget.Category,
		&budget.LimitMinor,
		&budget.AccountID,
		&budget.IsActive,
		&budget.WarningThresholdPercent,
		&budget.CreatedAt,
		&budget.UpdatedAt,
		&budget.Revision,
	)
}

func (s *Service) List(ctx context.Context, userID string) ([]Budget, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT `+budgetColumns+`
		FROM budgets
		WHERE user_id = $1::uuid AND deleted_at IS NULL
		ORDER BY created_at DESC
	`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Budget, 0)
	for rows.Next() {
		var budget Budget
		if err := scanBudget(rows, &budget); err != nil {
			return nil, err
		}
		items = append(items, budget)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Get(ctx context.Context, userID, budgetID string) (Budget, error) {
	if !isUUID(budgetID) {
		return Budget{}, ErrNotFound
	}

	var budget Budget
	err := scanBudget(s.pool.QueryRow(ctx, `
		SELECT `+budgetColumns+`
		FROM budgets
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, budgetID, userID), &budget)
	if errors.Is(err, pgx.ErrNoRows) {
		return Budget{}, ErrNotFound
	}
	if err != nil {
		return Budget{}, err
	}
	return budget, nil
}

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (Budget, error) {
	category := strings.TrimSpace(input.Category)
	if category == "" {
		return Budget{}, fmt.Errorf("%w: category is required", ErrValidation)
	}
	if input.LimitMinor <= 0 {
		return Budget{}, fmt.Errorf("%w: limit_minor must be positive", ErrValidation)
	}

	threshold := int32(80)
	if input.WarningThresholdPercent != nil {
		threshold = *input.WarningThresholdPercent
	}
	if threshold < 1 || threshold > 100 {
		return Budget{}, fmt.Errorf("%w: warning_threshold_percent must be between 1 and 100", ErrValidation)
	}

	isActive := true
	if input.IsActive != nil {
		isActive = *input.IsActive
	}

	accountID, err := normalizeOptionalString(input.AccountID)
	if err != nil {
		return Budget{}, err
	}
	if err := s.ensureAccount(ctx, userID, accountID); err != nil {
		return Budget{}, err
	}

	var budget Budget
	err = scanBudget(s.pool.QueryRow(ctx, `
		INSERT INTO budgets (
			user_id, category, limit_minor, account_id,
			is_active, warning_threshold_percent
		)
		VALUES ($1::uuid, $2, $3, $4::uuid, $5, $6)
		RETURNING `+budgetColumns+`
	`, userID, category, input.LimitMinor, accountID, isActive, threshold), &budget)
	if err != nil {
		return Budget{}, err
	}
	return budget, nil
}

func (s *Service) Patch(ctx context.Context, userID, budgetID string, input PatchInput) (Budget, error) {
	if !isUUID(budgetID) {
		return Budget{}, ErrNotFound
	}

	sets := make([]string, 0, 6)
	args := make([]any, 0, 8)
	argIndex := 1

	if input.Category != nil {
		value := strings.TrimSpace(*input.Category)
		if value == "" {
			return Budget{}, fmt.Errorf("%w: category cannot be empty", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("category = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.LimitMinor != nil {
		if *input.LimitMinor <= 0 {
			return Budget{}, fmt.Errorf("%w: limit_minor must be positive", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("limit_minor = $%d", argIndex))
		args = append(args, *input.LimitMinor)
		argIndex++
	}
	if input.AccountID != nil {
		accountID, err := normalizeOptionalString(input.AccountID)
		if err != nil {
			return Budget{}, err
		}
		if err := s.ensureAccount(ctx, userID, accountID); err != nil {
			return Budget{}, err
		}
		sets = append(sets, fmt.Sprintf("account_id = $%d::uuid", argIndex))
		args = append(args, accountID)
		argIndex++
	}
	if input.IsActive != nil {
		sets = append(sets, fmt.Sprintf("is_active = $%d", argIndex))
		args = append(args, *input.IsActive)
		argIndex++
	}
	if input.WarningThresholdPercent != nil {
		value := *input.WarningThresholdPercent
		if value < 1 || value > 100 {
			return Budget{}, fmt.Errorf("%w: warning_threshold_percent must be between 1 and 100", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("warning_threshold_percent = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}

	if len(sets) == 0 {
		return s.Get(ctx, userID, budgetID)
	}

	sets = append(sets, "updated_at = now()", "revision = revision + 1")
	args = append(args, budgetID, userID)

	query := `
		UPDATE budgets
		SET ` + strings.Join(sets, ", ") + `
		WHERE id = $` + fmt.Sprintf("%d", argIndex) + `::uuid
		  AND user_id = $` + fmt.Sprintf("%d", argIndex+1) + `::uuid
		  AND deleted_at IS NULL
		RETURNING ` + budgetColumns

	var budget Budget
	err := scanBudget(s.pool.QueryRow(ctx, query, args...), &budget)
	if errors.Is(err, pgx.ErrNoRows) {
		return Budget{}, ErrNotFound
	}
	if err != nil {
		return Budget{}, err
	}
	return budget, nil
}

func (s *Service) Delete(ctx context.Context, userID, budgetID string) error {
	if !isUUID(budgetID) {
		return ErrNotFound
	}

	tag, err := s.pool.Exec(ctx, `
		UPDATE budgets
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, budgetID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrNotFound
	}
	return nil
}

func (s *Service) ensureAccount(ctx context.Context, userID string, accountID *string) error {
	if accountID == nil {
		return nil
	}
	var exists bool
	err := s.pool.QueryRow(ctx, `
		SELECT true
		FROM accounts
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, *accountID, userID).Scan(&exists)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrAccountNotFound
	}
	if err != nil {
		return err
	}
	return nil
}

func normalizeOptionalString(value *string) (*string, error) {
	if value == nil {
		return nil, nil
	}
	trimmed := strings.TrimSpace(*value)
	if trimmed == "" {
		return nil, nil
	}
	if !isUUID(trimmed) {
		return nil, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
	}
	return &trimmed, nil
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
