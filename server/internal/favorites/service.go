package favorites

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgxpool"
)

var (
	ErrNotFound        = errors.New("favorite not found")
	ErrAccountNotFound = errors.New("account not found")
	ErrValidation      = errors.New("validation error")
	ErrNameExists      = errors.New("favorite name already exists")
)

type FavoriteTx struct {
	ID           string    `json:"id"`
	Name         string    `json:"name"`
	Type         string    `json:"type"`
	AmountMinor  int64     `json:"amount_minor"`
	Category     string    `json:"category"`
	AccountID    string    `json:"account_id"`
	Note         *string   `json:"note"`
	SpendingType *string   `json:"spending_type"`
	CreatedAt    time.Time `json:"created_at"`
	UpdatedAt    time.Time `json:"updated_at"`
	Revision     int64     `json:"revision"`
}

type CreateInput struct {
	Name         string
	Type         string
	AmountMinor  int64
	Category     string
	AccountID    string
	Note         *string
	SpendingType *string
}

type PatchInput struct {
	Name         *string
	Type         *string
	AmountMinor  *int64
	Category     *string
	AccountID    *string
	Note         *string
	SpendingType *string
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const favoriteColumns = `
	id::text,
	name,
	type,
	amount_minor,
	category,
	account_id::text,
	note,
	spending_type,
	created_at,
	updated_at,
	revision
`

func scanFavorite(row interface{ Scan(...any) error }, favorite *FavoriteTx) error {
	return row.Scan(
		&favorite.ID,
		&favorite.Name,
		&favorite.Type,
		&favorite.AmountMinor,
		&favorite.Category,
		&favorite.AccountID,
		&favorite.Note,
		&favorite.SpendingType,
		&favorite.CreatedAt,
		&favorite.UpdatedAt,
		&favorite.Revision,
	)
}

func (s *Service) List(ctx context.Context, userID string) ([]FavoriteTx, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT `+favoriteColumns+`
		FROM favorite_tx
		WHERE user_id = $1::uuid AND deleted_at IS NULL
		ORDER BY created_at DESC
	`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]FavoriteTx, 0)
	for rows.Next() {
		var favorite FavoriteTx
		if err := scanFavorite(rows, &favorite); err != nil {
			return nil, err
		}
		items = append(items, favorite)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Get(ctx context.Context, userID, favoriteID string) (FavoriteTx, error) {
	if !isUUID(favoriteID) {
		return FavoriteTx{}, ErrNotFound
	}

	var favorite FavoriteTx
	err := scanFavorite(s.pool.QueryRow(ctx, `
		SELECT `+favoriteColumns+`
		FROM favorite_tx
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, favoriteID, userID), &favorite)
	if errors.Is(err, pgx.ErrNoRows) {
		return FavoriteTx{}, ErrNotFound
	}
	if err != nil {
		return FavoriteTx{}, err
	}
	return favorite, nil
}

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (FavoriteTx, error) {
	name := strings.TrimSpace(input.Name)
	if name == "" {
		return FavoriteTx{}, fmt.Errorf("%w: name is required", ErrValidation)
	}
	transactionType, err := normalizeType(input.Type)
	if err != nil {
		return FavoriteTx{}, err
	}
	if input.AmountMinor <= 0 {
		return FavoriteTx{}, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
	}
	category := strings.TrimSpace(input.Category)
	if category == "" {
		return FavoriteTx{}, fmt.Errorf("%w: category is required", ErrValidation)
	}
	if !isUUID(input.AccountID) {
		return FavoriteTx{}, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
	}
	spendingType, err := normalizeOptionalSpendingType(input.SpendingType)
	if err != nil {
		return FavoriteTx{}, err
	}
	note := normalizeOptionalString(input.Note)

	if err := s.ensureAccount(ctx, userID, input.AccountID); err != nil {
		return FavoriteTx{}, err
	}
	exists, err := s.nameExists(ctx, userID, name, "")
	if err != nil {
		return FavoriteTx{}, err
	}
	if exists {
		return FavoriteTx{}, ErrNameExists
	}

	var favorite FavoriteTx
	err = scanFavorite(s.pool.QueryRow(ctx, `
		INSERT INTO favorite_tx (
			user_id, name, type, amount_minor, category, account_id,
			note, spending_type
		)
		VALUES ($1::uuid, $2, $3, $4, $5, $6::uuid, $7, $8)
		RETURNING `+favoriteColumns+`
	`, userID, name, transactionType, input.AmountMinor, category, input.AccountID,
		note, spendingType), &favorite)
	if isUniqueViolation(err) {
		return FavoriteTx{}, ErrNameExists
	}
	if err != nil {
		return FavoriteTx{}, err
	}
	return favorite, nil
}

func (s *Service) Patch(ctx context.Context, userID, favoriteID string, input PatchInput) (FavoriteTx, error) {
	if !isUUID(favoriteID) {
		return FavoriteTx{}, ErrNotFound
	}

	sets := make([]string, 0, 8)
	args := make([]any, 0, 10)
	argIndex := 1

	if input.Name != nil {
		value := strings.TrimSpace(*input.Name)
		if value == "" {
			return FavoriteTx{}, fmt.Errorf("%w: name cannot be empty", ErrValidation)
		}
		exists, err := s.nameExists(ctx, userID, value, favoriteID)
		if err != nil {
			return FavoriteTx{}, err
		}
		if exists {
			return FavoriteTx{}, ErrNameExists
		}
		sets = append(sets, fmt.Sprintf("name = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.Type != nil {
		value, err := normalizeType(*input.Type)
		if err != nil {
			return FavoriteTx{}, err
		}
		sets = append(sets, fmt.Sprintf("type = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.AmountMinor != nil {
		if *input.AmountMinor <= 0 {
			return FavoriteTx{}, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("amount_minor = $%d", argIndex))
		args = append(args, *input.AmountMinor)
		argIndex++
	}
	if input.Category != nil {
		value := strings.TrimSpace(*input.Category)
		if value == "" {
			return FavoriteTx{}, fmt.Errorf("%w: category cannot be empty", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("category = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}
	if input.AccountID != nil {
		if !isUUID(*input.AccountID) {
			return FavoriteTx{}, fmt.Errorf("%w: account_id must be a UUID", ErrValidation)
		}
		if err := s.ensureAccount(ctx, userID, *input.AccountID); err != nil {
			return FavoriteTx{}, err
		}
		sets = append(sets, fmt.Sprintf("account_id = $%d::uuid", argIndex))
		args = append(args, *input.AccountID)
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
			return FavoriteTx{}, err
		}
		sets = append(sets, fmt.Sprintf("spending_type = $%d", argIndex))
		args = append(args, value)
		argIndex++
	}

	if len(sets) == 0 {
		return s.Get(ctx, userID, favoriteID)
	}

	sets = append(sets, "updated_at = now()", "revision = revision + 1")
	args = append(args, favoriteID, userID)

	query := `
		UPDATE favorite_tx
		SET ` + strings.Join(sets, ", ") + `
		WHERE id = $` + fmt.Sprintf("%d", argIndex) + `::uuid
		  AND user_id = $` + fmt.Sprintf("%d", argIndex+1) + `::uuid
		  AND deleted_at IS NULL
		RETURNING ` + favoriteColumns

	var favorite FavoriteTx
	err := scanFavorite(s.pool.QueryRow(ctx, query, args...), &favorite)
	if isUniqueViolation(err) {
		return FavoriteTx{}, ErrNameExists
	}
	if errors.Is(err, pgx.ErrNoRows) {
		return FavoriteTx{}, ErrNotFound
	}
	if err != nil {
		return FavoriteTx{}, err
	}
	return favorite, nil
}

func (s *Service) Delete(ctx context.Context, userID, favoriteID string) error {
	if !isUUID(favoriteID) {
		return ErrNotFound
	}

	tag, err := s.pool.Exec(ctx, `
		UPDATE favorite_tx
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, favoriteID, userID)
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

func (s *Service) nameExists(ctx context.Context, userID, name, excludeID string) (bool, error) {
	var exists bool
	err := s.pool.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1
			FROM favorite_tx
			WHERE user_id = $1::uuid
			  AND name = $2
			  AND deleted_at IS NULL
			  AND ($3::uuid IS NULL OR id <> $3::uuid)
		)
	`, userID, name, nullableUUID(excludeID)).Scan(&exists)
	if err != nil {
		return false, err
	}
	return exists, nil
}

func nullableUUID(value string) *string {
	if value == "" {
		return nil
	}
	return &value
}

func isUniqueViolation(err error) bool {
	var pgErr *pgconn.PgError
	return errors.As(err, &pgErr) && pgErr.Code == "23505"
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
