package transactions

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
	testUserA = "00000000-0000-0000-0000-000000000015"
	testUserB = "00000000-0000-0000-0000-000000000016"
)

func TestTransactionsServiceIntegration(t *testing.T) {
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
			DELETE FROM tx
			WHERE user_id IN ($1::uuid, $2::uuid)
			  AND reverses_transaction_id IS NOT NULL
		`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM tx WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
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

	expenseAccount := createAccount(t, ctx, pool, testUserA, "expense")
	expenseTx, created, err := service.Create(ctx, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 10000,
		AccountID:   expenseAccount,
		Category:    "Food",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000041",
	})
	if err != nil {
		t.Fatalf("create expense: %v", err)
	}
	if !created {
		t.Fatal("expense created = false, want true")
	}
	if balance := accountBalance(t, ctx, pool, expenseAccount); balance != -10000 {
		t.Fatalf("expense balance = %d, want -10000", balance)
	}
	if expenseTx.Type != "expense" || expenseTx.AmountMinor != 10000 {
		t.Fatalf("unexpected expense tx: %+v", expenseTx)
	}

	incomeAccount := createAccount(t, ctx, pool, testUserA, "income")
	_, created, err = service.Create(ctx, testUserA, CreateInput{
		Type:        "income",
		AmountMinor: 5000,
		AccountID:   incomeAccount,
		Category:    "Salary",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000042",
	})
	if err != nil {
		t.Fatalf("create income: %v", err)
	}
	if !created {
		t.Fatal("income created = false, want true")
	}
	if balance := accountBalance(t, ctx, pool, incomeAccount); balance != 5000 {
		t.Fatalf("income balance = %d, want 5000", balance)
	}

	idempotentAccount := createAccount(t, ctx, pool, testUserA, "idempotent")
	idempotentInput := CreateInput{
		Type:        "expense",
		AmountMinor: 1000,
		AccountID:   idempotentAccount,
		Category:    "Food",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000043",
	}
	first, created, err := service.Create(ctx, testUserA, idempotentInput)
	if err != nil || !created {
		t.Fatalf("first idempotent create: created=%v err=%v", created, err)
	}
	second, created, err := service.Create(ctx, testUserA, idempotentInput)
	if err != nil {
		t.Fatalf("second idempotent create: %v", err)
	}
	if created {
		t.Fatal("second idempotent create = true, want false")
	}
	if first.ID != second.ID {
		t.Fatalf("idempotent ids differ: %q vs %q", first.ID, second.ID)
	}
	if balance := accountBalance(t, ctx, pool, idempotentAccount); balance != -1000 {
		t.Fatalf("idempotent balance = %d, want -1000", balance)
	}

	deleteAccount := createAccount(t, ctx, pool, testUserA, "delete")
	deleteTx := mustCreate(t, ctx, service, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 2000,
		AccountID:   deleteAccount,
		Category:    "Food",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000044",
	})
	if err := service.Delete(ctx, testUserA, deleteTx.ID); err != nil {
		t.Fatalf("delete transaction: %v", err)
	}
	if balance := accountBalance(t, ctx, pool, deleteAccount); balance != 0 {
		t.Fatalf("balance after delete = %d, want 0", balance)
	}
	if _, err := service.Get(ctx, testUserA, deleteTx.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("get deleted transaction error = %v, want ErrNotFound", err)
	}
	if err := service.Delete(ctx, testUserA, deleteTx.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("second delete error = %v, want ErrNotFound", err)
	}

	voidAccount := createAccount(t, ctx, pool, testUserA, "void")
	voidOriginal := mustCreate(t, ctx, service, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 3000,
		AccountID:   voidAccount,
		Category:    "Food",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000045",
	})
	voidOperationID := "00000000-0000-4000-8000-000000000046"
	voidResult, err := service.Void(ctx, testUserA, voidOriginal.ID, voidOperationID)
	if err != nil {
		t.Fatalf("void transaction: %v", err)
	}
	if !voidResult.WasCreated {
		t.Fatal("void WasCreated = false, want true")
	}
	if voidResult.Reversal.Type != "income" || voidResult.Reversal.AmountMinor != 3000 {
		t.Fatalf("unexpected reversal: %+v", voidResult.Reversal)
	}
	if voidResult.Reversal.ReversesTransactionID == nil || *voidResult.Reversal.ReversesTransactionID != voidOriginal.ID {
		t.Fatalf("reversal link = %v, want %q", voidResult.Reversal.ReversesTransactionID, voidOriginal.ID)
	}
	if balance := accountBalance(t, ctx, pool, voidAccount); balance != 0 {
		t.Fatalf("balance after void = %d, want 0", balance)
	}
	if _, err := service.Get(ctx, testUserA, voidOriginal.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("get voided transaction error = %v, want ErrNotFound", err)
	}
	voidAgain, err := service.Void(ctx, testUserA, voidOriginal.ID, voidOperationID)
	if err != nil {
		t.Fatalf("second void: %v", err)
	}
	if voidAgain.WasCreated {
		t.Fatal("second void WasCreated = true, want false")
	}
	if voidAgain.Reversal.ID != voidResult.Reversal.ID {
		t.Fatalf("second void reversal id changed: %q vs %q", voidAgain.Reversal.ID, voidResult.Reversal.ID)
	}
	if balance := accountBalance(t, ctx, pool, voidAccount); balance != 0 {
		t.Fatalf("balance after second void = %d, want 0", balance)
	}

	patchAccount := createAccount(t, ctx, pool, testUserA, "patch")
	patchTx := mustCreate(t, ctx, service, testUserA, CreateInput{
		Type:        "income",
		AmountMinor: 700,
		AccountID:   patchAccount,
		Category:    "Other",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000047",
	})
	note := "updated note"
	patched, err := service.PatchNote(ctx, testUserA, patchTx.ID, &note)
	if err != nil {
		t.Fatalf("patch note: %v", err)
	}
	if patched.Note == nil || *patched.Note != note || patched.Revision <= patchTx.Revision {
		t.Fatalf("unexpected patched transaction: %+v", patched)
	}

	updateAccount := createAccount(t, ctx, pool, testUserA, "update")
	updateTx := mustCreate(t, ctx, service, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 1000,
		AccountID:   updateAccount,
		Category:    "Food",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000051",
	})
	if balance := accountBalance(t, ctx, pool, updateAccount); balance != -1000 {
		t.Fatalf("update account balance = %d, want -1000", balance)
	}

	newAmount := int64(2000)
	updated, err := service.Update(ctx, testUserA, updateTx.ID, UpdateInput{AmountMinor: &newAmount})
	if err != nil {
		t.Fatalf("update amount: %v", err)
	}
	if updated.AmountMinor != 2000 || updated.Revision <= updateTx.Revision {
		t.Fatalf("unexpected amount update: %+v", updated)
	}
	if balance := accountBalance(t, ctx, pool, updateAccount); balance != -2000 {
		t.Fatalf("balance after amount update = %d, want -2000", balance)
	}

	incomeType := "income"
	updated, err = service.Update(ctx, testUserA, updateTx.ID, UpdateInput{Type: &incomeType})
	if err != nil {
		t.Fatalf("update type: %v", err)
	}
	if updated.Type != "income" {
		t.Fatalf("type = %q, want income", updated.Type)
	}
	if balance := accountBalance(t, ctx, pool, updateAccount); balance != 2000 {
		t.Fatalf("balance after type update = %d, want 2000", balance)
	}

	moveAccount := createAccount(t, ctx, pool, testUserA, "move")
	updated, err = service.Update(ctx, testUserA, updateTx.ID, UpdateInput{AccountID: &moveAccount})
	if err != nil {
		t.Fatalf("update account: %v", err)
	}
	if updated.AccountID != moveAccount {
		t.Fatalf("account id = %q, want %q", updated.AccountID, moveAccount)
	}
	if balance := accountBalance(t, ctx, pool, updateAccount); balance != 0 {
		t.Fatalf("old account balance = %d, want 0", balance)
	}
	if balance := accountBalance(t, ctx, pool, moveAccount); balance != 2000 {
		t.Fatalf("new account balance = %d, want 2000", balance)
	}

	wrongRevision := updateTx.Revision
	if _, err := service.Update(ctx, testUserA, updateTx.ID,
		UpdateInput{AmountMinor: &newAmount, BaseRevision: &wrongRevision}); !errors.Is(err, ErrRevisionConflict) {
		t.Fatalf("stale revision error = %v, want ErrRevisionConflict", err)
	}
	foreignUpdateAccount := createAccount(t, ctx, pool, testUserB, "foreign-update")
	if _, err := service.Update(ctx, testUserA, updateTx.ID,
		UpdateInput{AccountID: &foreignUpdateAccount}); !errors.Is(err, ErrAccountNotFound) {
		t.Fatalf("foreign account error = %v, want ErrAccountNotFound", err)
	}

	var transferID string
	if err := pool.QueryRow(ctx, `
		INSERT INTO tx (user_id, account_id, type, amount_minor, category, occurred_on, operation_id)
		VALUES ($1::uuid, $2::uuid, 'transfer', 100, 'transfer', '2026-11-22'::date, gen_random_uuid())
		RETURNING id::text
	`, testUserA, updateAccount).Scan(&transferID); err != nil {
		t.Fatalf("create transfer tx: %v", err)
	}
	transferNote := "cannot edit"
	if _, err := service.Update(ctx, testUserA, transferID,
		UpdateInput{Note: &transferNote}); !errors.Is(err, ErrUnsupportedType) {
		t.Fatalf("transfer update error = %v, want ErrUnsupportedType", err)
	}

	if _, _, err := service.Create(ctx, testUserA, CreateInput{
		Type:        "transfer",
		AmountMinor: 1,
		AccountID:   expenseAccount,
		Category:    "Other",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000048",
	}); !errors.Is(err, ErrUnsupportedType) {
		t.Fatalf("transfer error = %v, want ErrUnsupportedType", err)
	}

	if _, _, err := service.Create(ctx, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 0,
		AccountID:   expenseAccount,
		Category:    "Other",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000049",
	}); !errors.Is(err, ErrValidation) {
		t.Fatalf("zero amount error = %v, want ErrValidation", err)
	}

	otherUserAccount := createAccount(t, ctx, pool, testUserB, "other")
	if _, _, err := service.Create(ctx, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 100,
		AccountID:   otherUserAccount,
		Category:    "Other",
		OccurredOn:  "2026-11-22",
		OperationID: "00000000-0000-4000-8000-000000000050",
	}); !errors.Is(err, ErrAccountNotFound) {
		t.Fatalf("other user account error = %v, want ErrAccountNotFound", err)
	}

	filterAccount := createAccount(t, ctx, pool, testUserA, "filter")
	mustCreate(t, ctx, service, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 100,
		AccountID:   filterAccount,
		Category:    "Filter",
		OccurredOn:  "2026-01-10",
		OperationID: "00000000-0000-4000-8000-000000000051",
	})
	mustCreate(t, ctx, service, testUserA, CreateInput{
		Type:        "income",
		AmountMinor: 200,
		AccountID:   filterAccount,
		Category:    "Filter",
		OccurredOn:  "2026-02-10",
		OperationID: "00000000-0000-4000-8000-000000000052",
	})

	filtered, err := service.List(ctx, testUserA, ListFilter{
		From:      "2026-02-01",
		To:        "2026-02-28",
		AccountID: filterAccount,
		Type:      "income",
	})
	if err != nil {
		t.Fatalf("list filtered: %v", err)
	}
	if len(filtered) != 1 || filtered[0].OccurredOn != "2026-02-10" || filtered[0].Type != "income" {
		t.Fatalf("unexpected filtered transactions: %+v", filtered)
	}

	expenses, err := service.List(ctx, testUserA, ListFilter{Type: "expense"})
	if err != nil {
		t.Fatalf("list expenses: %v", err)
	}
	if len(expenses) == 0 {
		t.Fatal("expected at least one expense")
	}
	for _, transaction := range expenses {
		if transaction.Type != "expense" {
			t.Fatalf("non-expense in expenses: %+v", transaction)
		}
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

func mustCreate(t *testing.T, ctx context.Context, service *Service, userID string, input CreateInput) Transaction {
	t.Helper()
	transaction, created, err := service.Create(ctx, userID, input)
	if err != nil {
		t.Fatalf("create transaction: %v", err)
	}
	if !created {
		t.Fatal("create transaction returned created=false")
	}
	return transaction
}
