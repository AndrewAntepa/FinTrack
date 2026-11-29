package budgets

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
	testUserA = "00000000-0000-0000-0000-000000000031"
	testUserB = "00000000-0000-0000-0000-000000000032"
)

func TestBudgetsServiceIntegration(t *testing.T) {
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

		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM budgets WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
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

	threshold := int32(90)
	budget, err := service.Create(ctx, testUserA, CreateInput{
		Category:                "Food",
		LimitMinor:              100000,
		AccountID:               &account,
		WarningThresholdPercent: &threshold,
	})
	if err != nil {
		t.Fatalf("create budget: %v", err)
	}
	if budget.Category != "Food" || budget.LimitMinor != 100000 || budget.WarningThresholdPercent != 90 {
		t.Fatalf("unexpected budget: %+v", budget)
	}
	if !budget.IsActive {
		t.Fatal("new budget IsActive = false, want true")
	}
	if budget.AccountID == nil || *budget.AccountID != account {
		t.Fatalf("unexpected account_id: %v", budget.AccountID)
	}

	defaultBudget, err := service.Create(ctx, testUserA, CreateInput{
		Category:   "Transport",
		LimitMinor: 50000,
	})
	if err != nil {
		t.Fatalf("create default budget: %v", err)
	}
	if defaultBudget.WarningThresholdPercent != 80 || defaultBudget.AccountID != nil {
		t.Fatalf("unexpected default budget: %+v", defaultBudget)
	}

	if _, err := service.Create(ctx, testUserA, CreateInput{
		Category:                "Invalid",
		LimitMinor:              1000,
		WarningThresholdPercent: int32Ptr(101),
	}); !errors.Is(err, ErrValidation) {
		t.Fatalf("invalid threshold error = %v, want ErrValidation", err)
	}

	if _, err := service.Create(ctx, testUserA, CreateInput{
		Category:   "NoLimit",
		LimitMinor: 0,
	}); !errors.Is(err, ErrValidation) {
		t.Fatalf("invalid limit error = %v, want ErrValidation", err)
	}

	foreignAccount := createAccount(t, ctx, pool, testUserB, "foreign")
	if _, err := service.Create(ctx, testUserA, CreateInput{
		Category:   "Foreign",
		LimitMinor: 1000,
		AccountID:  &foreignAccount,
	}); !errors.Is(err, ErrAccountNotFound) {
		t.Fatalf("foreign account error = %v, want ErrAccountNotFound", err)
	}

	patched, err := service.Patch(ctx, testUserA, budget.ID, PatchInput{
		LimitMinor:              int64Ptr(120000),
		WarningThresholdPercent: int32Ptr(75),
		IsActive:                boolPtr(false),
	})
	if err != nil {
		t.Fatalf("patch budget: %v", err)
	}
	if patched.LimitMinor != 120000 || patched.WarningThresholdPercent != 75 || patched.IsActive {
		t.Fatalf("unexpected patched budget: %+v", patched)
	}
	if patched.Revision != budget.Revision+1 {
		t.Fatalf("revision = %d, want %d", patched.Revision, budget.Revision+1)
	}

	items, err := service.List(ctx, testUserA)
	if err != nil {
		t.Fatalf("list budgets: %v", err)
	}
	if len(items) != 2 {
		t.Fatalf("list length = %d, want 2", len(items))
	}

	if _, err := service.Get(ctx, testUserB, budget.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user get error = %v, want ErrNotFound", err)
	}
	if err := service.Delete(ctx, testUserB, budget.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user delete error = %v, want ErrNotFound", err)
	}

	if err := service.Delete(ctx, testUserA, budget.ID); err != nil {
		t.Fatalf("delete budget: %v", err)
	}
	if _, err := service.Get(ctx, testUserA, budget.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("get deleted budget error = %v, want ErrNotFound", err)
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

func int64Ptr(value int64) *int64 {
	return &value
}

func int32Ptr(value int32) *int32 {
	return &value
}

func boolPtr(value bool) *bool {
	return &value
}
