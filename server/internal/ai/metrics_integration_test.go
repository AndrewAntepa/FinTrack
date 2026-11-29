package ai

import (
	"context"
	"math"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/db"
)

const testSnapshotUser = "00000000-0000-0000-0000-000000000031"

func TestBuildSnapshotIntegration(t *testing.T) {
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
	pool := database.Pool()

	cleanup := func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()

		_, _ = pool.Exec(cleanupCtx, `DELETE FROM debt_repayments WHERE debt_id IN (SELECT id FROM debts WHERE user_id = $1::uuid) OR account_id IN (SELECT id FROM accounts WHERE user_id = $1::uuid)`, testSnapshotUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM balance_adjustments WHERE account_id IN (SELECT id FROM accounts WHERE user_id = $1::uuid)`, testSnapshotUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM tx WHERE user_id = $1::uuid`, testSnapshotUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM budgets WHERE user_id = $1::uuid`, testSnapshotUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM goals WHERE user_id = $1::uuid`, testSnapshotUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM recurring_tx WHERE user_id = $1::uuid`, testSnapshotUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM debts WHERE user_id = $1::uuid`, testSnapshotUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM accounts WHERE user_id = $1::uuid`, testSnapshotUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM users WHERE id = $1::uuid`, testSnapshotUser)
	}
	cleanup()
	t.Cleanup(cleanup)

	if _, err := pool.Exec(ctx, `INSERT INTO users (id) VALUES ($1::uuid)`, testSnapshotUser); err != nil {
		t.Fatalf("create user: %v", err)
	}

	var bankID, creditID string
	if err := pool.QueryRow(ctx, `
		INSERT INTO accounts (user_id, name, type, balance_minor)
		VALUES ($1::uuid, 'Bank', 'bank', 100000)
		RETURNING id::text
	`, testSnapshotUser).Scan(&bankID); err != nil {
		t.Fatalf("create bank account: %v", err)
	}
	if err := pool.QueryRow(ctx, `
		INSERT INTO accounts (user_id, name, type, balance_minor, credit_limit_minor)
		VALUES ($1::uuid, 'Credit', 'credit_card', 20000, 100000)
		RETURNING id::text
	`, testSnapshotUser).Scan(&creditID); err != nil {
		t.Fatalf("create credit account: %v", err)
	}

	now := snapshotNow()
	today := dateOnly(now)
	first := startOfMonth(now)
	previousDay := first.AddDate(0, 0, -1)
	previousMonth := first.AddDate(0, -1, 0)

	insertTx := func(accountID string, targetAccountID any, txType string, amount int64,
		category string, occurredOn time.Time, spendingType any) {
		t.Helper()
		if _, err := pool.Exec(ctx, `
			INSERT INTO tx (user_id, account_id, target_account_id, type, amount_minor,
				category, occurred_on, spending_type, operation_id)
			VALUES ($1::uuid, $2::uuid, $3::uuid, $4, $5, $6, $7::date, $8, gen_random_uuid())
		`, testSnapshotUser, accountID, targetAccountID, txType, amount, category,
			formatDate(occurredOn), spendingType); err != nil {
			t.Fatalf("insert %s tx: %v", txType, err)
		}
	}

	insertTx(bankID, nil, "income", 50000, "salary", today, nil)
	insertTx(bankID, nil, "income", 10000, "gift", today, nil)
	insertTx(bankID, nil, "expense", 10000, "Food", today, "necessary")
	insertTx(bankID, nil, "expense", 5000, "Food", today, "wants")
	insertTx(bankID, nil, "expense", 3000, "Transport", today, "necessary")
	insertTx(creditID, nil, "expense", 2000, "Food", today, "wants")
	insertTx(bankID, creditID, "credit_payment", 2000, "credit_card", today, nil)
	insertTx(bankID, bankID, "transfer", 1000, "transfer", today, nil)
	insertTx(bankID, nil, "goal_deposit", 1000, "goal", today, nil)
	insertTx(bankID, nil, "debt_repayment", 500, "debt", today, nil)
	insertTx(bankID, nil, "expense", 4000, "Food", previousMonth, "necessary")
	insertTx(bankID, nil, "expense", 4000, "Food", previousDay, "necessary")

	if _, err := pool.Exec(ctx, `
		INSERT INTO budgets (user_id, category, limit_minor, is_active)
		VALUES ($1::uuid, 'Food', 15000, true)
	`, testSnapshotUser); err != nil {
		t.Fatalf("insert budget: %v", err)
	}
	if _, err := pool.Exec(ctx, `
		INSERT INTO goals (user_id, name, target_amount_minor, saved_amount_minor,
			target_on, priority, status, include_in_total)
		VALUES ($1::uuid, 'Vacation', 50000, 10000, $2::date, 'high', 'active', false)
	`, testSnapshotUser, formatDate(today.AddDate(0, 0, 30))); err != nil {
		t.Fatalf("insert goal: %v", err)
	}
	if _, err := pool.Exec(ctx, `
		INSERT INTO debts (user_id, counterparty, direction, original_amount_minor,
			remaining_amount_minor)
		VALUES ($1::uuid, 'Friend', 'i_owe', 7000, 7000)
	`, testSnapshotUser); err != nil {
		t.Fatalf("insert debt: %v", err)
	}
	if _, err := pool.Exec(ctx, `
		INSERT INTO recurring_tx (user_id, type, amount_minor, category, account_id,
			frequency, start_on, next_run_on, is_active)
		VALUES
			($1::uuid, 'expense', 1000, 'Subscriptions', $2::uuid, 'monthly', $3::date, $3::date, true),
			($1::uuid, 'expense', 100, 'Food', $2::uuid, 'weekly', $3::date, $3::date, true)
	`, testSnapshotUser, bankID, formatDate(today)); err != nil {
		t.Fatalf("insert recurring: %v", err)
	}

	snapshot, err := BuildSnapshot(ctx, pool, testSnapshotUser, PeriodInput{Type: "this_month"})
	if err != nil {
		t.Fatalf("BuildSnapshot() error = %v", err)
	}

	if snapshot.Summary.IncomeMinor != 60000 {
		t.Fatalf("income = %d, want 60000", snapshot.Summary.IncomeMinor)
	}
	if snapshot.Summary.ExpenseMinor != 20000 {
		t.Fatalf("expense = %d, want 20000", snapshot.Summary.ExpenseMinor)
	}
	if snapshot.Summary.NetMinor != 40000 {
		t.Fatalf("net = %d, want 40000", snapshot.Summary.NetMinor)
	}

	if len(snapshot.Categories) == 0 || snapshot.Categories[0].Category != "Food" {
		t.Fatalf("unexpected categories: %+v", snapshot.Categories)
	}
	if snapshot.Categories[0].ExpenseMinor != 15000 || snapshot.Categories[0].SharePct != 75 {
		t.Fatalf("unexpected Food category: %+v", snapshot.Categories[0])
	}
	if snapshot.Categories[0].MomChangePct <= 0 {
		t.Fatalf("Food MoM = %.1f, want > 0", snapshot.Categories[0].MomChangePct)
	}

	if len(snapshot.Budgets) != 1 {
		t.Fatalf("budgets = %d, want 1", len(snapshot.Budgets))
	}
	if snapshot.Budgets[0].SpentMinor != 15000 || !snapshot.Budgets[0].IsOver {
		t.Fatalf("unexpected budget: %+v", snapshot.Budgets[0])
	}

	if snapshot.Recurring.MonthlyTotalMinor != 1433 || snapshot.Recurring.ItemsCount != 2 {
		t.Fatalf("unexpected recurring: %+v", snapshot.Recurring)
	}

	if len(snapshot.Goals) != 1 || snapshot.Goals[0].SavedMinor != 10000 ||
		snapshot.Goals[0].RemainingMinor != 40000 {
		t.Fatalf("unexpected goals: %+v", snapshot.Goals)
	}

	if snapshot.Debts.IOweMinor != 7000 || snapshot.Debts.ActiveCount != 1 {
		t.Fatalf("unexpected debts: %+v", snapshot.Debts)
	}

	if snapshot.NetWorth.TotalMinor != 80000 || snapshot.NetWorth.ReservedMinor != 10000 ||
		snapshot.NetWorth.FreeMinor != 90000 {
		t.Fatalf("unexpected net worth: %+v", snapshot.NetWorth)
	}

	expectedAvg := int64(math.Round(20000 / float64(today.Day())))
	if snapshot.Forecast.AvgDailyMinor != expectedAvg {
		t.Fatalf("forecast avg = %d, want %d", snapshot.Forecast.AvgDailyMinor, expectedAvg)
	}
	if snapshot.Forecast.DaysLeft != daysInMonth(today)-today.Day() {
		t.Fatalf("days left = %d", snapshot.Forecast.DaysLeft)
	}

	if len(snapshot.Anomalies) == 0 {
		t.Fatal("anomalies are empty, want Food 10000")
	}
	if snapshot.Anomalies[0].Category != "Food" || snapshot.Anomalies[0].AmountMinor != 10000 ||
		snapshot.Anomalies[0].AvgCategoryMinor != 4000 {
		t.Fatalf("unexpected anomaly: %+v", snapshot.Anomalies[0])
	}

	if snapshot.TopExpense == nil || snapshot.TopExpense.AmountMinor != 10000 ||
		snapshot.TopExpense.Category != "Food" {
		t.Fatalf("unexpected top expense: %+v", snapshot.TopExpense)
	}
}
