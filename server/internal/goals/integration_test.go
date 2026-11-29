package goals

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
	testUserA = "00000000-0000-0000-0000-000000000023"
	testUserB = "00000000-0000-0000-0000-000000000024"
)

func TestGoalsServiceIntegration(t *testing.T) {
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

		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM tx WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM goals WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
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
	account := createAccount(t, ctx, pool, testUserA, 200000)

	created, err := service.Create(ctx, testUserA, CreateInput{
		Name:              "Vacation",
		TargetAmountMinor: 100000,
		TargetOn:          ptr("2027-01-01"),
		Description:       ptr("trip"),
		Priority:          "high",
		IncludeInTotal:    true,
		InitialSavedMinor: 30000,
		FromAccountID:     account,
		OperationID:       "00000000-0000-4000-8000-000000000091",
	})
	if err != nil {
		t.Fatalf("create goal with initial: %v", err)
	}
	if !created.WasCreated {
		t.Fatal("created goal WasCreated = false, want true")
	}
	if created.Goal.SavedAmountMinor != 30000 || created.Goal.Status != "active" {
		t.Fatalf("unexpected initial goal: %+v", created.Goal)
	}
	if created.InitialTx == nil || created.InitialTx.Type != "goal_initial" {
		t.Fatalf("unexpected initial tx: %+v", created.InitialTx)
	}
	if balance := accountBalance(t, ctx, pool, account); balance != 170000 {
		t.Fatalf("account balance after initial = %d, want 170000", balance)
	}
	initialTx := txByOperation(t, ctx, pool, "00000000-0000-4000-8000-000000000091")
	if initialTx.Type != "goal_initial" || initialTx.GroupID == nil || *initialTx.GroupID != created.Goal.ID {
		t.Fatalf("unexpected initial tx row: %+v", initialTx)
	}

	deposit, err := service.Deposit(ctx, testUserA, created.Goal.ID, TransferInput{
		AccountID:   account,
		AmountMinor: 50000,
		OccurredOn:  "2026-11-22",
		Note:        ptr("deposit"),
		OperationID: "00000000-0000-4000-8000-000000000092",
	})
	if err != nil {
		t.Fatalf("deposit 50000: %v", err)
	}
	if deposit.Goal.SavedAmountMinor != 80000 || deposit.Goal.Status != "active" {
		t.Fatalf("unexpected deposit goal: %+v", deposit.Goal)
	}
	if balance := accountBalance(t, ctx, pool, account); balance != 120000 {
		t.Fatalf("account balance after deposit = %d, want 120000", balance)
	}

	deposit, err = service.Deposit(ctx, testUserA, created.Goal.ID, TransferInput{
		AccountID:   account,
		AmountMinor: 20000,
		OccurredOn:  "2026-11-23",
		OperationID: "00000000-0000-4000-8000-000000000093",
	})
	if err != nil {
		t.Fatalf("deposit 20000: %v", err)
	}
	if deposit.Goal.SavedAmountMinor != 100000 || deposit.Goal.Status != "completed" {
		t.Fatalf("unexpected completed goal: %+v", deposit.Goal)
	}

	withdraw, err := service.Withdraw(ctx, testUserA, created.Goal.ID, TransferInput{
		AccountID:   account,
		AmountMinor: 30000,
		OccurredOn:  "2026-11-24",
		OperationID: "00000000-0000-4000-8000-000000000094",
	})
	if err != nil {
		t.Fatalf("withdraw 30000: %v", err)
	}
	if withdraw.Goal.SavedAmountMinor != 70000 || withdraw.Goal.Status != "active" {
		t.Fatalf("unexpected withdraw goal: %+v", withdraw.Goal)
	}
	if balance := accountBalance(t, ctx, pool, account); balance != 130000 {
		t.Fatalf("account balance after withdraw = %d, want 130000", balance)
	}
	withdrawTx := txByOperation(t, ctx, pool, "00000000-0000-4000-8000-000000000094")
	if withdrawTx.Type != "goal_withdraw" || withdrawTx.GroupID == nil || *withdrawTx.GroupID != created.Goal.ID {
		t.Fatalf("unexpected withdraw tx row: %+v", withdrawTx)
	}

	if _, err := service.Withdraw(ctx, testUserA, created.Goal.ID, TransferInput{
		AccountID:   account,
		AmountMinor: 999999,
		OccurredOn:  "2026-11-24",
		OperationID: "00000000-0000-4000-8000-000000000095",
	}); !errors.Is(err, ErrInsufficientSaved) {
		t.Fatalf("over-withdraw error = %v, want ErrInsufficientSaved", err)
	}

	if _, err := service.Deposit(ctx, testUserA, created.Goal.ID, TransferInput{
		AccountID:   account,
		AmountMinor: 999999,
		OccurredOn:  "2026-11-24",
		OperationID: "00000000-0000-4000-8000-000000000096",
	}); !errors.Is(err, ErrInsufficientFunds) {
		t.Fatalf("over-deposit error = %v, want ErrInsufficientFunds", err)
	}

	idempotentGoal, err := service.Create(ctx, testUserA, CreateInput{
		Name:              "Idempotent",
		TargetAmountMinor: 5000,
		Priority:          "medium",
		IncludeInTotal:    true,
	})
	if err != nil {
		t.Fatalf("create idempotent goal: %v", err)
	}
	idempotentInput := TransferInput{
		AccountID:   account,
		AmountMinor: 1000,
		OccurredOn:  "2026-11-25",
		OperationID: "00000000-0000-4000-8000-000000000097",
	}
	firstDeposit, err := service.Deposit(ctx, testUserA, idempotentGoal.Goal.ID, idempotentInput)
	if err != nil {
		t.Fatalf("first idempotent deposit: %v", err)
	}
	secondDeposit, err := service.Deposit(ctx, testUserA, idempotentGoal.Goal.ID, idempotentInput)
	if err != nil {
		t.Fatalf("second idempotent deposit: %v", err)
	}
	if firstDeposit.Tx.ID != secondDeposit.Tx.ID {
		t.Fatalf("idempotent tx ids differ: %q vs %q", firstDeposit.Tx.ID, secondDeposit.Tx.ID)
	}
	if firstDeposit.WasCreated == false || secondDeposit.WasCreated == true {
		t.Fatalf("unexpected WasCreated flags: %v, %v", firstDeposit.WasCreated, secondDeposit.WasCreated)
	}
	if balance := accountBalance(t, ctx, pool, account); balance != 129000 {
		t.Fatalf("account balance after idempotent deposit = %d, want 129000", balance)
	}
	if count := txCountByOperation(t, ctx, pool, "00000000-0000-4000-8000-000000000097"); count != 1 {
		t.Fatalf("idempotent tx count = %d, want 1", count)
	}
	if goal, err := service.Get(ctx, testUserA, idempotentGoal.Goal.ID); err != nil || goal.SavedAmountMinor != 1000 {
		t.Fatalf("idempotent goal after deposits = %+v, %v", goal, err)
	}

	if err := service.Delete(ctx, testUserA, created.Goal.ID); !errors.Is(err, ErrGoalHasSavings) {
		t.Fatalf("delete goal with savings error = %v, want ErrGoalHasSavings", err)
	}

	deletable, err := service.Create(ctx, testUserA, CreateInput{
		Name:              "Deletable",
		TargetAmountMinor: 1000,
		Priority:          "low",
		IncludeInTotal:    true,
	})
	if err != nil {
		t.Fatalf("create deletable goal: %v", err)
	}
	if err := service.Delete(ctx, testUserA, deletable.Goal.ID); err != nil {
		t.Fatalf("delete empty goal: %v", err)
	}
	if _, err := service.Get(ctx, testUserA, deletable.Goal.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("get deleted goal error = %v, want ErrNotFound", err)
	}

	patched, err := service.Patch(ctx, testUserA, idempotentGoal.Goal.ID, PatchInput{
		TargetAmountMinor: int64Ptr(500),
	})
	if err != nil {
		t.Fatalf("patch target below saved: %v", err)
	}
	if patched.Status != "completed" {
		t.Fatalf("status = %q, want completed", patched.Status)
	}
	patched, err = service.Patch(ctx, testUserA, idempotentGoal.Goal.ID, PatchInput{
		TargetAmountMinor: int64Ptr(2000),
	})
	if err != nil {
		t.Fatalf("patch target above saved: %v", err)
	}
	if patched.Status != "active" {
		t.Fatalf("status = %q, want active", patched.Status)
	}

	otherGoal, err := service.Create(ctx, testUserB, CreateInput{
		Name:              "Other",
		TargetAmountMinor: 1000,
		Priority:          "medium",
		IncludeInTotal:    true,
	})
	if err != nil {
		t.Fatalf("create other user goal: %v", err)
	}
	if _, err := service.Get(ctx, testUserA, otherGoal.Goal.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user get error = %v, want ErrNotFound", err)
	}
	if _, err := service.Deposit(ctx, testUserA, otherGoal.Goal.ID, TransferInput{
		AccountID:   account,
		AmountMinor: 100,
		OccurredOn:  "2026-11-25",
		OperationID: "00000000-0000-4000-8000-000000000098",
	}); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user deposit error = %v, want ErrNotFound", err)
	}

	activeGoals, err := service.List(ctx, testUserA, "active")
	if err != nil {
		t.Fatalf("list active goals: %v", err)
	}
	for _, goal := range activeGoals {
		if goal.Status != "active" {
			t.Fatalf("unexpected status in active list: %+v", goal)
		}
	}
}

type txRow struct {
	Type    string
	GroupID *string
}

func txByOperation(t *testing.T, ctx context.Context, pool *pgxpool.Pool, operationID string) txRow {
	t.Helper()
	var row txRow
	if err := pool.QueryRow(ctx, `
		SELECT type, op_group_id::text FROM tx WHERE operation_id = $1::uuid
	`, operationID).Scan(&row.Type, &row.GroupID); err != nil {
		t.Fatalf("get tx by operation: %v", err)
	}
	return row
}

func txCountByOperation(t *testing.T, ctx context.Context, pool *pgxpool.Pool, operationID string) int {
	t.Helper()
	var count int
	if err := pool.QueryRow(ctx, `
		SELECT COUNT(*) FROM tx WHERE operation_id = $1::uuid
	`, operationID).Scan(&count); err != nil {
		t.Fatalf("count tx by operation: %v", err)
	}
	return count
}

func createAccount(t *testing.T, ctx context.Context, pool *pgxpool.Pool, userID string, balance int64) string {
	t.Helper()
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO accounts (user_id, name, type, balance_minor)
		VALUES ($1::uuid, 'goal-test', 'cash', $2)
		RETURNING id::text
	`, userID, balance).Scan(&id); err != nil {
		t.Fatalf("create account: %v", err)
	}
	return id
}

func accountBalance(t *testing.T, ctx context.Context, pool *pgxpool.Pool, accountID string) int64 {
	t.Helper()
	var balance int64
	if err := pool.QueryRow(ctx, `
		SELECT balance_minor FROM accounts WHERE id = $1::uuid
	`, accountID).Scan(&balance); err != nil {
		t.Fatalf("get account balance: %v", err)
	}
	return balance
}

func ptr(value string) *string {
	return &value
}

func int64Ptr(value int64) *int64 {
	return &value
}
