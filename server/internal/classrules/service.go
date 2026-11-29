package classrules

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
	ErrNotFound   = errors.New("classification rule not found")
	ErrValidation = errors.New("validation error")
)

type Rule struct {
	ID           string    `json:"id"`
	Pattern      string    `json:"pattern"`
	Category     string    `json:"category"`
	SpendingType string    `json:"spending_type"`
	CreatedAt    time.Time `json:"created_at"`
	UpdatedAt    time.Time `json:"updated_at"`
	Revision     int64     `json:"revision"`
}

type CreateInput struct {
	Pattern      string
	Category     string
	SpendingType string
}

type PatchInput struct {
	Pattern      *string
	Category     *string
	SpendingType *string
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const ruleColumns = `
	id::text,
	pattern,
	category,
	spending_type,
	created_at,
	updated_at,
	revision
`

func scanRule(row interface{ Scan(...any) error }, rule *Rule) error {
	return row.Scan(
		&rule.ID,
		&rule.Pattern,
		&rule.Category,
		&rule.SpendingType,
		&rule.CreatedAt,
		&rule.UpdatedAt,
		&rule.Revision,
	)
}

func (s *Service) List(ctx context.Context, userID string) ([]Rule, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT `+ruleColumns+`
		FROM user_classification_rules
		WHERE user_id = $1::uuid AND deleted_at IS NULL
		ORDER BY created_at DESC
	`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Rule, 0)
	for rows.Next() {
		var rule Rule
		if err := scanRule(rows, &rule); err != nil {
			return nil, err
		}
		items = append(items, rule)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Get(ctx context.Context, userID, ruleID string) (Rule, error) {
	if !isUUID(ruleID) {
		return Rule{}, ErrNotFound
	}

	var rule Rule
	err := scanRule(s.pool.QueryRow(ctx, `
		SELECT `+ruleColumns+`
		FROM user_classification_rules
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, ruleID, userID), &rule)
	if errors.Is(err, pgx.ErrNoRows) {
		return Rule{}, ErrNotFound
	}
	if err != nil {
		return Rule{}, err
	}
	return rule, nil
}

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (Rule, error) {
	pattern := strings.TrimSpace(input.Pattern)
	if pattern == "" {
		return Rule{}, fmt.Errorf("%w: pattern is required", ErrValidation)
	}
	category := strings.TrimSpace(input.Category)
	if category == "" {
		return Rule{}, fmt.Errorf("%w: category is required", ErrValidation)
	}
	spendingType, err := normalizeSpendingType(input.SpendingType)
	if err != nil {
		return Rule{}, err
	}

	var rule Rule
	err = scanRule(s.pool.QueryRow(ctx, `
		INSERT INTO user_classification_rules (user_id, pattern, category, spending_type)
		VALUES ($1::uuid, $2, $3, $4)
		RETURNING `+ruleColumns+`
	`, userID, pattern, category, spendingType), &rule)
	if err != nil {
		return Rule{}, err
	}
	return rule, nil
}

func (s *Service) Patch(ctx context.Context, userID, ruleID string, input PatchInput) (Rule, error) {
	if !isUUID(ruleID) {
		return Rule{}, ErrNotFound
	}

	sets := make([]string, 0, 3)
	args := make([]any, 0, 5)
	argIndex := 1

	if input.Pattern != nil {
		value := strings.TrimSpace(*input.Pattern)
		if value == "" {
			return Rule{}, fmt.Errorf("%w: pattern cannot be empty", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("pattern = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.Category != nil {
		value := strings.TrimSpace(*input.Category)
		if value == "" {
			return Rule{}, fmt.Errorf("%w: category cannot be empty", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("category = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.SpendingType != nil {
		value, err := normalizeSpendingType(*input.SpendingType)
		if err != nil {
			return Rule{}, err
		}
		sets = append(sets, fmt.Sprintf("spending_type = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}

	if len(sets) == 0 {
		return s.Get(ctx, userID, ruleID)
	}

	sets = append(sets, "updated_at = now()", "revision = revision + 1")
	args = append(args, ruleID, userID)

	query := `
		UPDATE user_classification_rules
		SET ` + strings.Join(sets, ", ") + `
		WHERE id = $` + fmt.Sprintf("%d", argIndex) + `::uuid
		  AND user_id = $` + fmt.Sprintf("%d", argIndex+1) + `::uuid
		  AND deleted_at IS NULL
		RETURNING ` + ruleColumns

	var rule Rule
	err := scanRule(s.pool.QueryRow(ctx, query, args...), &rule)
	if errors.Is(err, pgx.ErrNoRows) {
		return Rule{}, ErrNotFound
	}
	if err != nil {
		return Rule{}, err
	}
	return rule, nil
}

func (s *Service) Delete(ctx context.Context, userID, ruleID string) error {
	if !isUUID(ruleID) {
		return ErrNotFound
	}

	tag, err := s.pool.Exec(ctx, `
		UPDATE user_classification_rules
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, ruleID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrNotFound
	}
	return nil
}

func normalizeSpendingType(value string) (string, error) {
	normalized := strings.ToLower(strings.TrimSpace(value))
	switch normalized {
	case "necessary", "wants", "impulsive", "regular":
		return normalized, nil
	default:
		return "", fmt.Errorf("%w: spending_type must be necessary, wants, impulsive, or regular", ErrValidation)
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
