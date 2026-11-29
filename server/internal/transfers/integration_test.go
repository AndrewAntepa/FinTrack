package transfers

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
	testUserA = "00000000-0000-0000-0000-000000000017"
	testUserB = "00000000-0000-0000-0000-000000000018"
)

func TestTransfersServiceIntegration(t *testing.T) {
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

	cash := createAccount(t, ctx, pool, testUserA, "cash", "cash", 50000)
	bank := createAccount(t, ctx, pool, testUserA, "bank", "bank", 10000)
	credit := createAccount(t, ctx, pool, testUserA, "credit", "credit_card", 10000)

	transferOperationID := "00000000-0000-4000-8000-000000000061"
	transferResult, created, err := service.Transfer(ctx, testUserA, TransferInput{
		FromAccountID: cash,
		ToAccountID:   bank,
		AmountMinor:   5000,
		OccurredOn:    "2026-11-22",
		Note:          ptr("move"),
		OperationID:   transferOperationID,
	})
	if err != nil {
		t.Fatalf("transfer: %v", err)
	}
	if !created {
		t.Fatal("transfer created = false, want true")
	}
	if balance := accountBalance(t, ctx, pool, cash); balance != 45000 {
		t.Fatalf("cash balance = %d, want 45000", balance)
	}
	if balance := accountBalance(t, ctx, pool, bank); balance != 15000 {
		t.Fatalf("bank balance = %d, want 15000", balance)
	}
	if transferResult.Out.Type != "transfer" || transferResult.In.Type != "transfer" {
		t.Fatalf("unexpected transfer types: %+v", transferResult)
	}

	rows := transferRows(t, ctx, pool, transferOperationID)
	if len(rows) != 2 {
		t.Fatalf("transfer tx rows = %d, want 2", len(rows))
	}
	rowsByAccount := make(map[string]txRow, 2)
	for _, row := range rows {
		rowsByAccount[row.AccountID] = row
	}
	outRow, okOut := rowsByAccount[cash]
	inRow, okIn := rowsByAccount[bank]
	if !okOut || !okIn {
		t.Fatalf("unexpected transfer accounts: %+v", rows)
	}
	if outRow.GroupID == nil || inRow.GroupID == nil || *outRow.GroupID != transferOperationID || *inRow.GroupID != transferOperationID {
		t.Fatalf("unexpected op_group_id: %+v", rows)
	}
	if outRow.Type != "transfer" || inRow.Type != "transfer" {
		t.Fatalf("unexpected transfer row types: %+v", rows)
	}
	expectedOut := uuidv5(transferOperationID + ":out")
	expectedIn := uuidv5(transferOperationID + ":in")
	if outRow.OperationID != expectedOut || inRow.OperationID != expectedIn {
		t.Fatalf("unexpected derived operation ids: %+v", rows)
	}
	if outRow.TargetID == nil || *outRow.TargetID != bank || inRow.TargetID == nil || *inRow.TargetID != cash {
		t.Fatalf("unexpected transfer targets: %+v", rows)
	}

	repeat, created, err := service.Transfer(ctx, testUserA, TransferInput{
		FromAccountID: cash,
		ToAccountID:   bank,
		AmountMinor:   5000,
		OccurredOn:    "2026-11-22",
		Note:          ptr("move"),
		OperationID:   transferOperationID,
	})
	if err != nil {
		t.Fatalf("repeat transfer: %v", err)
	}
	if created {
		t.Fatal("repeat transfer created = true, want false")
	}
	if repeat.Out.ID != transferResult.Out.ID || repeat.In.ID != transferResult.In.ID {
		t.Fatalf("repeat transfer ids changed: %+v vs %+v", repeat, transferResult)
	}
	if balance := accountBalance(t, ctx, pool, cash); balance != 45000 {
		t.Fatalf("cash balance after repeat = %d, want 45000", balance)
	}
	if balance := accountBalance(t, ctx, pool, bank); balance != 15000 {
		t.Fatalf("bank balance after repeat = %d, want 15000", balance)
	}
	if rows := transferRows(t, ctx, pool, transferOperationID); len(rows) != 2 {
		t.Fatalf("tx rows after repeat = %d, want 2", len(rows))
	}

	if _, _, err := service.Transfer(ctx, testUserA, TransferInput{
		FromAccountID: cash,
		ToAccountID:   credit,
		AmountMinor:   1000,
		OccurredOn:    "2026-11-22",
		OperationID:   "00000000-0000-4000-8000-000000000062",
	}); !errors.Is(err, ErrUseCreditCardRepaymentEndpoint) {
		t.Fatalf("transfer to credit card error = %v, want ErrUseCreditCardRepaymentEndpoint", err)
	}

	if _, _, err := service.Transfer(ctx, testUserA, TransferInput{
		FromAccountID: credit,
		ToAccountID:   bank,
		AmountMinor:   1000,
		OccurredOn:    "2026-11-22",
		OperationID:   "00000000-0000-4000-8000-000000000063",
	}); !errors.Is(err, ErrTransferFromCreditCard) {
		t.Fatalf("transfer from credit card error = %v, want ErrTransferFromCreditCard", err)
	}

	if _, _, err := service.Transfer(ctx, testUserA, TransferInput{
		FromAccountID: cash,
		ToAccountID:   cash,
		AmountMinor:   1000,
		OccurredOn:    "2026-11-22",
		OperationID:   "00000000-0000-4000-8000-000000000064",
	}); !errors.Is(err, ErrSameAccount) {
		t.Fatalf("same account error = %v, want ErrSameAccount", err)
	}

	if _, _, err := service.Transfer(ctx, testUserA, TransferInput{
		FromAccountID: bank,
		ToAccountID:   cash,
		AmountMinor:   999999,
		OccurredOn:    "2026-11-22",
		OperationID:   "00000000-0000-4000-8000-000000000065",
	}); !errors.Is(err, ErrInsufficientFunds) {
		t.Fatalf("insufficient funds error = %v, want ErrInsufficientFunds", err)
	}

	repaymentOperationID := "00000000-0000-4000-8000-000000000066"
	repayment, created, err := service.CreditCardRepayment(ctx, testUserA, CreditCardRepaymentInput{
		FromAccountID:   cash,
		CreditAccountID: credit,
		AmountMinor:     3000,
		OccurredOn:      "2026-11-22",
		OperationID:     repaymentOperationID,
	})
	if err != nil {
		t.Fatalf("credit card repayment: %v", err)
	}
	if !created {
		t.Fatal("repayment created = false, want true")
	}
	if repayment.Tx.Type != "credit_payment" {
		t.Fatalf("repayment type = %q, want credit_payment", repayment.Tx.Type)
	}
	if balance := accountBalance(t, ctx, pool, cash); balance != 42000 {
		t.Fatalf("cash balance after repayment = %d, want 42000", balance)
	}
	if balance := accountBalance(t, ctx, pool, credit); balance != 7000 {
		t.Fatalf("credit balance after repayment = %d, want 7000", balance)
	}

	creditRows := creditPaymentRows(t, ctx, pool, repaymentOperationID)
	if len(creditRows) != 1 {
		t.Fatalf("credit payment rows = %d, want 1", len(creditRows))
	}
	if creditRows[0].GroupID == nil || *creditRows[0].GroupID != repaymentOperationID || creditRows[0].OperationID != uuidv5(repaymentOperationID+":credit_payment") {
		t.Fatalf("unexpected credit payment row: %+v", creditRows[0])
	}

	repeatRepayment, created, err := service.CreditCardRepayment(ctx, testUserA, CreditCardRepaymentInput{
		FromAccountID:   cash,
		CreditAccountID: credit,
		AmountMinor:     3000,
		OccurredOn:      "2026-11-22",
		OperationID:     repaymentOperationID,
	})
	if err != nil {
		t.Fatalf("repeat repayment: %v", err)
	}
	if created {
		t.Fatal("repeat repayment created = true, want false")
	}
	if repeatRepayment.Tx.ID != repayment.Tx.ID {
		t.Fatalf("repeat repayment id changed: %q vs %q", repeatRepayment.Tx.ID, repayment.Tx.ID)
	}
	if balance := accountBalance(t, ctx, pool, cash); balance != 42000 {
		t.Fatalf("cash balance after repeat repayment = %d, want 42000", balance)
	}
	if balance := accountBalance(t, ctx, pool, credit); balance != 7000 {
		t.Fatalf("credit balance after repeat repayment = %d, want 7000", balance)
	}
	if rows := creditPaymentRows(t, ctx, pool, repaymentOperationID); len(rows) != 1 {
		t.Fatalf("credit payment rows after repeat = %d, want 1", len(rows))
	}

	if _, _, err := service.CreditCardRepayment(ctx, testUserA, CreditCardRepaymentInput{
		FromAccountID:   cash,
		CreditAccountID: credit,
		AmountMinor:     8000,
		OccurredOn:      "2026-11-22",
		OperationID:     "00000000-0000-4000-8000-000000000067",
	}); !errors.Is(err, ErrOverpayment) {
		t.Fatalf("overpayment error = %v, want ErrOverpayment", err)
	}

	if _, _, err := service.CreditCardRepayment(ctx, testUserA, CreditCardRepaymentInput{
		FromAccountID:   credit,
		CreditAccountID: cash,
		AmountMinor:     1000,
		OccurredOn:      "2026-11-22",
		OperationID:     "00000000-0000-4000-8000-000000000068",
	}); !errors.Is(err, ErrTransferFromCreditCard) {
		t.Fatalf("repayment from credit error = %v, want ErrTransferFromCreditCard", err)
	}

	otherUserAccount := createAccount(t, ctx, pool, testUserB, "other", "cash", 10000)
	if _, _, err := service.Transfer(ctx, testUserA, TransferInput{
		FromAccountID: cash,
		ToAccountID:   otherUserAccount,
		AmountMinor:   1000,
		OccurredOn:    "2026-11-22",
		OperationID:   "00000000-0000-4000-8000-000000000069",
	}); !errors.Is(err, ErrAccountNotFound) {
		t.Fatalf("cross-user transfer error = %v, want ErrAccountNotFound", err)
	}
}

type txRow struct {
	Type        string
	AccountID   string
	TargetID    *string
	GroupID     *string
	OperationID string
}

func transferRows(t *testing.T, ctx context.Context, pool *pgxpool.Pool, groupID string) []txRow {
	t.Helper()
	return queryTxRows(t, ctx, pool, groupID, "transfer")
}

func creditPaymentRows(t *testing.T, ctx context.Context, pool *pgxpool.Pool, groupID string) []txRow {
	t.Helper()
	return queryTxRows(t, ctx, pool, groupID, "credit_payment")
}

func queryTxRows(t *testing.T, ctx context.Context, pool *pgxpool.Pool, groupID, transactionType string) []txRow {
	t.Helper()
	rows, err := pool.Query(ctx, `
		SELECT type, account_id::text, target_account_id::text, op_group_id::text, operation_id::text
		FROM tx
		WHERE op_group_id = $1::uuid AND type = $2
		ORDER BY account_id
	`, groupID, transactionType)
	if err != nil {
		t.Fatalf("query tx rows: %v", err)
	}
	defer rows.Close()

	result := make([]txRow, 0, 2)
	for rows.Next() {
		var row txRow
		if err := rows.Scan(&row.Type, &row.AccountID, &row.TargetID, &row.GroupID, &row.OperationID); err != nil {
			t.Fatalf("scan tx row: %v", err)
		}
		result = append(result, row)
	}
	if err := rows.Err(); err != nil {
		t.Fatalf("tx rows error: %v", err)
	}
	return result
}

func createAccount(t *testing.T, ctx context.Context, pool *pgxpool.Pool, userID, name, accountType string, balance int64) string {
	t.Helper()
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO accounts (user_id, name, type, balance_minor)
		VALUES ($1::uuid, $2, $3, $4)
		RETURNING id::text
	`, userID, name, accountType, balance).Scan(&id); err != nil {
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
