package accounts

import (
	"context"
	"errors"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/db"
)

const (
	testUserA = "00000000-0000-0000-0000-000000000011"
	testUserB = "00000000-0000-0000-0000-000000000012"
)

func TestAccountsServiceIntegration(t *testing.T) {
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

	noInitial, err := service.Create(ctx, testUserA, CreateInput{
		Name: "No initial",
		Type: "cash",
	})
	if err != nil {
		t.Fatalf("create without initial balance: %v", err)
	}
	if noInitial.BalanceMinor != 0 {
		t.Fatalf("balance = %d, want 0", noInitial.BalanceMinor)
	}

	withInitial, err := service.Create(ctx, testUserA, CreateInput{
		Name:                "With initial",
		Type:                "bank",
		InitialBalanceMinor: 10000,
	})
	if err != nil {
		t.Fatalf("create with initial balance: %v", err)
	}
	if withInitial.BalanceMinor != 10000 {
		t.Fatalf("balance = %d, want 10000", withInitial.BalanceMinor)
	}

	initialAdjustments, err := service.ListAdjustments(ctx, testUserA, withInitial.ID)
	if err != nil {
		t.Fatalf("list initial adjustments: %v", err)
	}
	if len(initialAdjustments) != 1 {
		t.Fatalf("initial adjustments = %d, want 1", len(initialAdjustments))
	}
	if initialAdjustments[0].AmountMinor != 10000 || initialAdjustments[0].Reason != "initial" {
		t.Fatalf("unexpected initial adjustment: %+v", initialAdjustments[0])
	}

	patched, err := service.Patch(ctx, testUserA, noInitial.ID, PatchInput{Name: stringPtr("Renamed")})
	if err != nil {
		t.Fatalf("patch account: %v", err)
	}
	if patched.Name != "Renamed" || patched.Revision <= noInitial.Revision {
		t.Fatalf("unexpected patched account: %+v", patched)
	}

	adjustmentAccount, err := service.Create(ctx, testUserA, CreateInput{
		Name: "Adjustment target",
		Type: "cash",
	})
	if err != nil {
		t.Fatalf("create adjustment target: %v", err)
	}

	operationID := "00000000-0000-4000-8000-000000000021"
	first, created, err := service.CreateAdjustment(ctx, testUserA, adjustmentAccount.ID, AdjustmentInput{
		AmountMinor: 5000,
		Reason:      "test",
		OperationID: operationID,
	})
	if err != nil {
		t.Fatalf("first adjustment: %v", err)
	}
	if !created {
		t.Fatal("first adjustment created = false, want true")
	}

	second, created, err := service.CreateAdjustment(ctx, testUserA, adjustmentAccount.ID, AdjustmentInput{
		AmountMinor: 5000,
		Reason:      "test",
		OperationID: operationID,
	})
	if err != nil {
		t.Fatalf("second adjustment: %v", err)
	}
	if created {
		t.Fatal("second adjustment created = true, want false")
	}
	if first.ID != second.ID {
		t.Fatalf("adjustment ids differ: %q vs %q", first.ID, second.ID)
	}

	updated, err := service.Get(ctx, testUserA, adjustmentAccount.ID)
	if err != nil {
		t.Fatalf("get adjusted account: %v", err)
	}
	if updated.BalanceMinor != 5000 {
		t.Fatalf("balance = %d, want 5000", updated.BalanceMinor)
	}

	adjustments, err := service.ListAdjustments(ctx, testUserA, adjustmentAccount.ID)
	if err != nil {
		t.Fatalf("list adjustments: %v", err)
	}
	if len(adjustments) != 1 {
		t.Fatalf("adjustments = %d, want 1", len(adjustments))
	}

	otherAccount, err := service.Create(ctx, testUserB, CreateInput{
		Name: "Other user",
		Type: "cash",
	})
	if err != nil {
		t.Fatalf("create other user account: %v", err)
	}

	userAAccounts, err := service.List(ctx, testUserA)
	if err != nil {
		t.Fatalf("list user A accounts: %v", err)
	}
	for _, account := range userAAccounts {
		if account.ID == otherAccount.ID {
			t.Fatal("user A can see user B account")
		}
	}
	if _, err := service.Get(ctx, testUserA, otherAccount.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user get error = %v, want ErrNotFound", err)
	}

	if err := service.Delete(ctx, testUserB, otherAccount.ID); !errors.Is(err, ErrLastAccount) {
		t.Fatalf("delete last account error = %v, want ErrLastAccount", err)
	}

	secondOther, err := service.Create(ctx, testUserB, CreateInput{
		Name: "Other user 2",
		Type: "cash",
	})
	if err != nil {
		t.Fatalf("create second other account: %v", err)
	}
	if err := service.Delete(ctx, testUserB, otherAccount.ID); err != nil {
		t.Fatalf("delete non-last account: %v", err)
	}
	if err := service.Delete(ctx, testUserB, secondOther.ID); !errors.Is(err, ErrLastAccount) {
		t.Fatalf("delete final account error = %v, want ErrLastAccount", err)
	}

	if _, err := service.Get(ctx, testUserA, otherAccount.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("deleted account get error = %v, want ErrNotFound", err)
	}
}

func stringPtr(value string) *string {
	return &value
}
