package favorites

import (
	"context"
	"errors"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/db"
	"github.com/jackc/pgx/v5/pgxpool"
)

const (
	testUserA = "00000000-0000-0000-0000-000000000035"
	testUserB = "00000000-0000-0000-0000-000000000036"
)

func TestFavoritesServiceIntegration(t *testing.T) {
	databaseURL := strings.TrimSpace(os.Getenv("TEST_DATABASE_URL"))
	if databaseURL == "" {
		t.Skip("TEST_DATABASE_URL is not set; skipping real database test")
	}

	if err := db.RunMigrations(databaseURL, "up"); err != nil {
		t.Fatalf("run migrations: %v", err)
	}

	ctx := context.Background()
	database, err := db.Open(ctx, databaseURL, 5*time.Second, 5*time.Second)
	if err != nil {
		t.Fatalf("open database: %v", err)
	}
	t.Cleanup(func() {
		database.Close()
	})

	cleanup := func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()

		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM favorite_tx WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `
			DELETE FROM balance_adjustments
			WHERE account_id IN (
				SELECT id FROM accounts WHERE user_id IN ($1::uuid, $2::uuid)
			)
		`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM accounts WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM users WHERE id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
	}
	cleanup()
	t.Cleanup(cleanup)

	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO users (id) VALUES ($1::uuid), ($2::uuid)
		ON CONFLICT (id) DO NOTHING
	`, testUserA, testUserB); err != nil {
		t.Fatalf("create test users: %v", err)
	}

	service := NewService(database.Pool())
	pool := database.Pool()
	account := createAccount(t, ctx, pool, testUserA, "cash")

	coffee, err := service.Create(ctx, testUserA, CreateInput{
		Name:         "Coffee",
		Type:         "expense",
		AmountMinor:  300,
		Category:     "Food",
		AccountID:    account,
		Note:         ptr("morning"),
		SpendingType: ptr("wants"),
	})
	if err != nil {
		t.Fatalf("create favorite: %v", err)
	}
	if coffee.Name != "Coffee" || coffee.AmountMinor != 300 {
		t.Fatalf("unexpected favorite: %+v", coffee)
	}

	if _, err := service.Create(ctx, testUserA, CreateInput{
		Name:        "Coffee",
		Type:        "expense",
		AmountMinor: 400,
		Category:    "Food",
		AccountID:   account,
	}); !errors.Is(err, ErrNameExists) {
		t.Fatalf("duplicate name error = %v, want ErrNameExists", err)
	}

	tea, err := service.Create(ctx, testUserA, CreateInput{
		Name:        "Tea",
		Type:        "expense",
		AmountMinor: 200,
		Category:    "Food",
		AccountID:   account,
	})
	if err != nil {
		t.Fatalf("create second favorite: %v", err)
	}

	if _, err := service.Patch(ctx, testUserA, tea.ID, PatchInput{Name: ptr("Coffee")}); !errors.Is(err, ErrNameExists) {
		t.Fatalf("rename to existing error = %v, want ErrNameExists", err)
	}

	renamed, err := service.Patch(ctx, testUserA, tea.ID, PatchInput{
		Name:        ptr("Juice"),
		AmountMinor: int64Ptr(500),
	})
	if err != nil {
		t.Fatalf("rename favorite: %v", err)
	}
	if renamed.Name != "Juice" || renamed.AmountMinor != 500 {
		t.Fatalf("unexpected renamed favorite: %+v", renamed)
	}

	items, err := service.List(ctx, testUserA)
	if err != nil {
		t.Fatalf("list favorites: %v", err)
	}
	if len(items) != 2 {
		t.Fatalf("list length = %d, want 2", len(items))
	}

	if _, err := service.Get(ctx, testUserB, coffee.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user get error = %v, want ErrNotFound", err)
	}
	if _, err := service.Patch(ctx, testUserB, coffee.ID, PatchInput{Name: ptr("Stolen")}); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user patch error = %v, want ErrNotFound", err)
	}

	if err := service.Delete(ctx, testUserA, coffee.ID); err != nil {
		t.Fatalf("delete favorite: %v", err)
	}
	if _, err := service.Get(ctx, testUserA, coffee.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("get deleted favorite error = %v, want ErrNotFound", err)
	}

	// The unique index is partial, so the name is free again after soft delete.
	recreated, err := service.Create(ctx, testUserA, CreateInput{
		Name:        "Coffee",
		Type:        "income",
		AmountMinor: 100,
		Category:    "Refund",
		AccountID:   account,
	})
	if err != nil {
		t.Fatalf("recreate favorite: %v", err)
	}
	if recreated.Type != "income" {
		t.Fatalf("recreated type = %q, want income", recreated.Type)
	}
}

func createAccount(t *testing.T, ctx context.Context, pool *pgxpool.Pool, userID, name string) string {
	t.Helper()
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO accounts (user_id, name, type, balance_minor)
		VALUES ($1::uuid, $2, 'cash', 0)
		RETURNING id::text
	`, userID, name).Scan(&id); err != nil {
		t.Fatalf("create account: %v", err)
	}
	return id
}

func ptr(value string) *string {
	return &value
}

func int64Ptr(value int64) *int64 {
	return &value
}
