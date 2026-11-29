package debts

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
	testUserA = "00000000-0000-0000-0000-000000000021"
	testUserB = "00000000-0000-0000-0000-000000000022"
)

func TestDebtsServiceIntegration(t *testing.T) {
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
			DELETE FROM debt_repayments
			WHERE debt_id IN (
				SELECT id FROM debts WHERE user_id IN ($1::uuid, $2::uuid)
			)
		`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM tx WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM debts WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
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

	payAccount := createAccount(t, ctx, pool, testUserA, "pay")
	receiveAccount := createAccount(t, ctx, pool, testUserA, "receive")

	debt, err := service.Create(ctx, testUserA, CreateInput{
		Counterparty:        "Alice",
		Direction:           "i_owe",
		OriginalAmountMinor: 10000,
		Description:         ptr("loan"),
		DueOn:               ptr("2027-01-01"),
	})
	if err != nil {
		t.Fatalf("create debt: %v", err)
	}
	if debt.RemainingAmountMinor != 10000 || debt.Direction != "i_owe" {
		t.Fatalf("unexpected debt: %+v", debt)
	}

	result, created, err := service.CreateRepayment(ctx, testUserA, debt.ID, RepaymentInput{
		AccountID:   payAccount,
		AmountMinor: 3000,
		OccurredOn:  "2026-11-22",
		Note:        ptr("first"),
		OperationID: "00000000-0000-4000-8000-000000000081",
	})
	if err != nil {
		t.Fatalf("repay 3000: %v", err)
	}
	if !created {
		t.Fatal("first repayment created = false, want true")
	}
	if result.Debt.RemainingAmountMinor != 7000 {
		t.Fatalf("remaining = %d, want 7000", result.Debt.RemainingAmountMinor)
	}
	if balance := accountBalance(t, ctx, pool, payAccount); balance != -3000 {
		t.Fatalf("pay account balance = %d, want -3000", balance)
	}
	if count := repaymentCount(t, ctx, pool, debt.ID); count != 1 {
		t.Fatalf("repayment count = %d, want 1", count)
	}
	if result.Tx.Type != "debt_repayment" || result.Tx.Category != "debt" {
		t.Fatalf("unexpected tx: %+v", result.Tx)
	}
	if result.Repayment.TxID != result.Tx.ID {
		t.Fatalf("repayment tx id = %q, tx = %q", result.Repayment.TxID, result.Tx.ID)
	}

	if _, _, err := service.CreateRepayment(ctx, testUserA, debt.ID, RepaymentInput{
		AccountID:   payAccount,
		AmountMinor: 8000,
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000082",
	}); !errors.Is(err, ErrOverpayment) {
		t.Fatalf("overpayment error = %v, want ErrOverpayment", err)
	}

	result, created, err = service.CreateRepayment(ctx, testUserA, debt.ID, RepaymentInput{
		AccountID:   payAccount,
		AmountMinor: 7000,
		OccurredOn:  "2026-11-23",
		OperationID: "00000000-0000-4000-8000-000000000083",
	})
	if err != nil {
		t.Fatalf("repay 7000: %v", err)
	}
	if !created || result.Debt.RemainingAmountMinor != 0 {
		t.Fatalf("unexpected final repayment: %+v", result)
	}
	if balance := accountBalance(t, ctx, pool, payAccount); balance != -10000 {
		t.Fatalf("pay account balance = %d, want -10000", balance)
	}

	idempotentDebt, err := service.Create(ctx, testUserA, CreateInput{
		Counterparty:        "Bob",
		Direction:           "i_owe",
		OriginalAmountMinor: 5000,
	})
	if err != nil {
		t.Fatalf("create idempotent debt: %v", err)
	}
	idempotentInput := RepaymentInput{
		AccountID:   payAccount,
		AmountMinor: 1000,
		OccurredOn:  "2026-11-24",
		OperationID: "00000000-0000-4000-8000-000000000084",
	}
	firstRepayment, created, err := service.CreateRepayment(ctx, testUserA, idempotentDebt.ID, idempotentInput)
	if err != nil || !created {
		t.Fatalf("first idempotent repayment: created=%v err=%v", created, err)
	}
	secondRepayment, created, err := service.CreateRepayment(ctx, testUserA, idempotentDebt.ID, idempotentInput)
	if err != nil {
		t.Fatalf("second idempotent repayment: %v", err)
	}
	if created {
		t.Fatal("second idempotent repayment created = true, want false")
	}
	if firstRepayment.Repayment.ID != secondRepayment.Repayment.ID {
		t.Fatalf("repayment ids differ: %q vs %q", firstRepayment.Repayment.ID, secondRepayment.Repayment.ID)
	}
	if count := repaymentCount(t, ctx, pool, idempotentDebt.ID); count != 1 {
		t.Fatalf("idempotent repayment count = %d, want 1", count)
	}
	if balance := accountBalance(t, ctx, pool, payAccount); balance != -11000 {
		t.Fatalf("balance after idempotent repayment = %d, want -11000", balance)
	}

	owedDebt, err := service.Create(ctx, testUserA, CreateInput{
		Counterparty:        "Carol",
		Direction:           "owed_to_me",
		OriginalAmountMinor: 5000,
	})
	if err != nil {
		t.Fatalf("create owed debt: %v", err)
	}
	owedResult, created, err := service.CreateRepayment(ctx, testUserA, owedDebt.ID, RepaymentInput{
		AccountID:   receiveAccount,
		AmountMinor: 5000,
		OccurredOn:  "2026-11-25",
		OperationID: "00000000-0000-4000-8000-000000000085",
	})
	if err != nil {
		t.Fatalf("owed repayment: %v", err)
	}
	if !created || owedResult.Debt.RemainingAmountMinor != 0 {
		t.Fatalf("unexpected owed repayment: %+v", owedResult)
	}
	if balance := accountBalance(t, ctx, pool, receiveAccount); balance != 5000 {
		t.Fatalf("receive account balance = %d, want 5000", balance)
	}

	if err := service.Delete(ctx, testUserA, debt.ID); !errors.Is(err, ErrHasRepayments) {
		t.Fatalf("delete debt with repayments error = %v, want ErrHasRepayments", err)
	}

	deletable, err := service.Create(ctx, testUserA, CreateInput{
		Counterparty:        "Dave",
		Direction:           "i_owe",
		OriginalAmountMinor: 1000,
	})
	if err != nil {
		t.Fatalf("create deletable debt: %v", err)
	}
	if err := service.Delete(ctx, testUserA, deletable.ID); err != nil {
		t.Fatalf("delete debt without repayments: %v", err)
	}
	if _, err := service.Get(ctx, testUserA, deletable.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("get deleted debt error = %v, want ErrNotFound", err)
	}

	patched, err := service.Patch(ctx, testUserA, idempotentDebt.ID, PatchInput{
		Counterparty: ptr("Bobby"),
		Description:  ptr("updated"),
		DueOn:        ptr("2027-02-01"),
	})
	if err != nil {
		t.Fatalf("patch debt: %v", err)
	}
	if patched.Counterparty != "Bobby" || patched.Description == nil || *patched.Description != "updated" || patched.DueOn == nil || *patched.DueOn != "2027-02-01" {
		t.Fatalf("unexpected patched debt: %+v", patched)
	}

	iOweList, err := service.List(ctx, testUserA, "i_owe")
	if err != nil {
		t.Fatalf("list i_owe: %v", err)
	}
	for _, item := range iOweList {
		if item.Direction != "i_owe" {
			t.Fatalf("unexpected direction in i_owe list: %+v", item)
		}
	}

	otherDebt, err := service.Create(ctx, testUserB, CreateInput{
		Counterparty:        "Eve",
		Direction:           "i_owe",
		OriginalAmountMinor: 2000,
	})
	if err != nil {
		t.Fatalf("create other user debt: %v", err)
	}
	if _, err := service.Get(ctx, testUserA, otherDebt.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user get error = %v, want ErrNotFound", err)
	}
	if _, _, err := service.CreateRepayment(ctx, testUserA, otherDebt.ID, RepaymentInput{
		AccountID:   payAccount,
		AmountMinor: 100,
		OccurredOn:  "2026-11-25",
		OperationID: "00000000-0000-4000-8000-000000000086",
	}); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user repayment error = %v, want ErrNotFound", err)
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

func repaymentCount(t *testing.T, ctx context.Context, pool *pgxpool.Pool, debtID string) int {
	t.Helper()
	var count int
	if err := pool.QueryRow(ctx, `
		SELECT COUNT(*) FROM debt_repayments WHERE debt_id = $1::uuid
	`, debtID).Scan(&count); err != nil {
		t.Fatalf("count repayments: %v", err)
	}
	return count
}

func ptr(value string) *string {
	return &value
}
