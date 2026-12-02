package categories

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgxpool"
)

var (
	ErrNotFound   = errors.New("category not found")
	ErrValidation = errors.New("validation error")
	ErrNameExists = errors.New("category name already exists")
)

const (
	maxCategoryNameRunes = 80
	maxCategoryMetaRunes = 32
)

// Category is a user-defined expense or income category.
type Category struct {
	ID        string    `json:"id"`
	Name      string    `json:"name"`
	Type      string    `json:"type"`
	Icon      *string   `json:"icon"`
	Color     *string   `json:"color"`
	SortOrder int32     `json:"sort_order"`
	CreatedAt time.Time `json:"created_at"`
	UpdatedAt time.Time `json:"updated_at"`
	Revision  int64     `json:"revision"`
}

type CreateInput struct {
	Name      string
	Type      string
	Icon      *string
	Color     *string
	SortOrder int32
}

type PatchInput struct {
	Name      *string
	Icon      *string
	Color     *string
	SortOrder *int32
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

const categoryColumns = `
	id::text,
	name,
	type,
	icon,
	color,
	sort_order,
	created_at,
	updated_at,
	revision
`

func scanCategory(row interface{ Scan(...any) error }, category *Category) error {
	return row.Scan(
		&category.ID,
		&category.Name,
		&category.Type,
		&category.Icon,
		&category.Color,
		&category.SortOrder,
		&category.CreatedAt,
		&category.UpdatedAt,
		&category.Revision,
	)
}

// List returns active categories ordered for the UI.
func (s *Service) List(ctx context.Context, userID string) ([]Category, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT `+categoryColumns+`
		FROM categories
		WHERE user_id = $1::uuid AND deleted_at IS NULL
		ORDER BY type ASC, sort_order ASC, lower(name) ASC
	`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]Category, 0)
	for rows.Next() {
		var category Category
		if err := scanCategory(rows, &category); err != nil {
			return nil, err
		}
		items = append(items, category)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func (s *Service) Create(ctx context.Context, userID string, input CreateInput) (Category, error) {
	name := strings.TrimSpace(input.Name)
	if name == "" {
		return Category{}, fmt.Errorf("%w: name is required", ErrValidation)
	}
	if utf8.RuneCountInString(name) > maxCategoryNameRunes {
		return Category{}, fmt.Errorf("%w: name is too long", ErrValidation)
	}
	categoryType, err := normalizeType(input.Type)
	if err != nil {
		return Category{}, err
	}
	icon := normalizeOptionalString(input.Icon)
	color := normalizeOptionalString(input.Color)
	if invalidCategoryMeta(icon, color) {
		return Category{}, fmt.Errorf("%w: icon or color is too long", ErrValidation)
	}

	exists, err := s.nameExists(ctx, userID, name, categoryType, "")
	if err != nil {
		return Category{}, err
	}
	if exists {
		return Category{}, ErrNameExists
	}

	var category Category
	err = scanCategory(s.pool.QueryRow(ctx, `
		INSERT INTO categories (user_id, name, type, icon, color, sort_order)
		VALUES ($1::uuid, $2, $3, $4, $5, $6)
		RETURNING `+categoryColumns+`
	`, userID, name, categoryType, icon, color, input.SortOrder), &category)
	if isUniqueViolation(err) {
		return Category{}, ErrNameExists
	}
	if err != nil {
		return Category{}, err
	}
	return category, nil
}

func (s *Service) Patch(ctx context.Context, userID, categoryID string, input PatchInput) (Category, error) {
	if !isUUID(categoryID) {
		return Category{}, ErrNotFound
	}

	sets := make([]string, 0, 5)
	args := make([]any, 0, 7)
	index := 1

	if input.Name != nil {
		value := strings.TrimSpace(*input.Name)
		if value == "" {
			return Category{}, fmt.Errorf("%w: name cannot be empty", ErrValidation)
		}
		if utf8.RuneCountInString(value) > maxCategoryNameRunes {
			return Category{}, fmt.Errorf("%w: name is too long", ErrValidation)
		}
		var categoryType string
		err := s.pool.QueryRow(ctx, `
			SELECT type FROM categories
			WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
		`, categoryID, userID).Scan(&categoryType)
		if errors.Is(err, pgx.ErrNoRows) {
			return Category{}, ErrNotFound
		}
		if err != nil {
			return Category{}, err
		}
		exists, err := s.nameExists(ctx, userID, value, categoryType, categoryID)
		if err != nil {
			return Category{}, err
		}
		if exists {
			return Category{}, ErrNameExists
		}
		sets = append(sets, fmt.Sprintf("name = $%d", index))
		args = append(args, value)
		index++
	}
	if input.Icon != nil {
		icon := normalizeOptionalString(input.Icon)
		if invalidMeta(icon) {
			return Category{}, fmt.Errorf("%w: icon is too long", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("icon = $%d", index))
		args = append(args, icon)
		index++
	}
	if input.Color != nil {
		color := normalizeOptionalString(input.Color)
		if invalidMeta(color) {
			return Category{}, fmt.Errorf("%w: color is too long", ErrValidation)
		}
		sets = append(sets, fmt.Sprintf("color = $%d", index))
		args = append(args, color)
		index++
	}
	if input.SortOrder != nil {
		sets = append(sets, fmt.Sprintf("sort_order = $%d", index))
		args = append(args, *input.SortOrder)
		index++
	}

	if len(sets) == 0 {
		return s.get(ctx, userID, categoryID)
	}

	sets = append(sets, "updated_at = now()", "revision = revision + 1")
	args = append(args, categoryID, userID)
	query := `
		UPDATE categories
		SET ` + strings.Join(sets, ", ") + `
		WHERE id = $` + fmt.Sprintf("%d", index) + `::uuid
		  AND user_id = $` + fmt.Sprintf("%d", index+1) + `::uuid
		  AND deleted_at IS NULL
		RETURNING ` + categoryColumns

	var category Category
	err := scanCategory(s.pool.QueryRow(ctx, query, args...), &category)
	if isUniqueViolation(err) {
		return Category{}, ErrNameExists
	}
	if errors.Is(err, pgx.ErrNoRows) {
		return Category{}, ErrNotFound
	}
	if err != nil {
		return Category{}, err
	}
	return category, nil
}

func (s *Service) Delete(ctx context.Context, userID, categoryID string) error {
	if !isUUID(categoryID) {
		return ErrNotFound
	}
	tag, err := s.pool.Exec(ctx, `
		UPDATE categories
		SET deleted_at = now(), updated_at = now(), revision = revision + 1
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, categoryID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrNotFound
	}
	return nil
}

func (s *Service) get(ctx context.Context, userID, categoryID string) (Category, error) {
	var category Category
	err := scanCategory(s.pool.QueryRow(ctx, `
		SELECT `+categoryColumns+`
		FROM categories
		WHERE id = $1::uuid AND user_id = $2::uuid AND deleted_at IS NULL
	`, categoryID, userID), &category)
	if errors.Is(err, pgx.ErrNoRows) {
		return Category{}, ErrNotFound
	}
	if err != nil {
		return Category{}, err
	}
	return category, nil
}

func (s *Service) nameExists(ctx context.Context, userID, name, categoryType, excludeID string) (bool, error) {
	var exists bool
	err := s.pool.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1
			FROM categories
			WHERE user_id = $1::uuid
			  AND type = $2
			  AND lower(name) = lower($3)
			  AND deleted_at IS NULL
			  AND ($4::uuid IS NULL OR id <> $4::uuid)
		)
	`, userID, categoryType, name, nullableUUID(excludeID)).Scan(&exists)
	if err != nil {
		return false, err
	}
	return exists, nil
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

func invalidCategoryMeta(icon, color *string) bool {
	return invalidMeta(icon) || invalidMeta(color)
}

func invalidMeta(value *string) bool {
	return value != nil && utf8.RuneCountInString(*value) > maxCategoryMetaRunes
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
