package recurring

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
	testUserA = "00000000-0000-0000-0000-000000000033"
	testUserB = "00000000-0000-0000-0000-000000000034"
)

func TestRecurringServiceIntegration(t *testing.T) {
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

		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM recurring_tx WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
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

	item, err := service.Create(ctx, testUserA, CreateInput{
		Type:         "expense",
		AmountMinor:  5000,
		Category:     "Rent",
		AccountID:    account,
		Frequency:    "monthly",
		StartOn:      "2026-12-01",
		Note:         ptr("monthly rent"),
		SpendingType: ptr("regular"),
	})
	if err != nil {
		t.Fatalf("create recurring: %v", err)
	}
	if item.NextRunOn != "2026-12-01" {
		t.Fatalf("next_run_on = %q, want 2026-12-01", item.NextRunOn)
	}
	if item.LastRunOn != nil {
		t.Fatalf("last_run_on = %v, want nil", item.LastRunOn)
	}
	if !item.IsActive || item.EndOn != nil {
		t.Fatalf("unexpected recurring: %+v", item)
	}

	patched, err := service.Patch(ctx, testUserA, item.ID, PatchInput{
		Frequency:   ptr("weekly"),
		StartOn:     ptr("2027-01-01"),
		AmountMinor: int64Ptr(6000),
	})
	if err != nil {
		t.Fatalf("patch recurring: %v", err)
	}
	if patched.NextRunOn != "2027-01-01" {
		t.Fatalf("next_run_on after patch = %q, want 2027-01-01", patched.NextRunOn)
	}
	if patched.Frequency != "weekly" || patched.AmountMinor != 6000 || patched.StartOn != "2027-01-01" {
		t.Fatalf("unexpected patched recurring: %+v", patched)
	}
	if patched.Revision != item.Revision+1 {
		t.Fatalf("revision = %d, want %d", patched.Revision, item.Revision+1)
	}

	// Moving the start earlier must not pull next_run_on backwards.
	earlier, err := service.Patch(ctx, testUserA, item.ID, PatchInput{StartOn: ptr("2026-11-01")})
	if err != nil {
		t.Fatalf("patch earlier start: %v", err)
	}
	if earlier.NextRunOn != "2027-01-01" {
		t.Fatalf("next_run_on = %q, want 2027-01-01", earlier.NextRunOn)
	}

	if _, err := service.Patch(ctx, testUserA, item.ID, PatchInput{
		EndOn: ptr("2026-10-01"),
	}); !errors.Is(err, ErrValidation) {
		t.Fatalf("end before start error = %v, want ErrValidation", err)
	}

	if _, err := service.Create(ctx, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 1000,
		Category:    "Bad",
		AccountID:   account,
		Frequency:   "monthly",
		StartOn:     "2026-12-10",
		EndOn:       ptr("2026-12-01"),
	}); !errors.Is(err, ErrValidation) {
		t.Fatalf("create end before start error = %v, want ErrValidation", err)
	}

	if _, err := service.Create(ctx, testUserA, CreateInput{
		Type:        "transfer",
		AmountMinor: 1000,
		Category:    "Bad",
		AccountID:   account,
		Frequency:   "monthly",
		StartOn:     "2026-12-10",
	}); !errors.Is(err, ErrValidation) {
		t.Fatalf("invalid type error = %v, want ErrValidation", err)
	}

	foreignAccount := createAccount(t, ctx, pool, testUserB, "foreign")
	if _, err := service.Create(ctx, testUserA, CreateInput{
		Type:        "expense",
		AmountMinor: 1000,
		Category:    "Foreign",
		AccountID:   foreignAccount,
		Frequency:   "monthly",
		StartOn:     "2026-12-10",
	}); !errors.Is(err, ErrAccountNotFound) {
		t.Fatalf("foreign account error = %v, want ErrAccountNotFound", err)
	}

	activeItems, err := service.List(ctx, testUserA, "true")
	if err != nil {
		t.Fatalf("list active recurring: %v", err)
	}
	if len(activeItems) != 1 {
		t.Fatalf("active list length = %d, want 1", len(activeItems))
	}

	if _, err := service.Patch(ctx, testUserA, item.ID, PatchInput{IsActive: boolPtr(false)}); err != nil {
		t.Fatalf("deactivate recurring: %v", err)
	}
	inactiveItems, err := service.List(ctx, testUserA, "false")
	if err != nil {
		t.Fatalf("list inactive recurring: %v", err)
	}
	if len(inactiveItems) != 1 {
		t.Fatalf("inactive list length = %d, want 1", len(inactiveItems))
	}

	if _, err := service.Get(ctx, testUserB, item.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user get error = %v, want ErrNotFound", err)
	}

	if err := service.Delete(ctx, testUserA, item.ID); err != nil {
		t.Fatalf("delete recurring: %v", err)
	}
	if _, err := service.Get(ctx, testUserA, item.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("get deleted recurring error = %v, want ErrNotFound", err)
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

func boolPtr(value bool) *bool {
	return &value
}

func TestRecurringGeneratorIntegration(t *testing.T) {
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
	t.Cleanup(func() { database.Close() })

	const generatorUser = "00000000-0000-0000-0000-000000000048"

	cleanup := func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM tx WHERE user_id = $1::uuid`, generatorUser)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM recurring_tx WHERE user_id = $1::uuid`, generatorUser)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM accounts WHERE user_id = $1::uuid`, generatorUser)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM users WHERE id = $1::uuid`, generatorUser)
	}
	cleanup()
	t.Cleanup(cleanup)

	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO users (id) VALUES ($1::uuid) ON CONFLICT (id) DO NOTHING
	`, generatorUser); err != nil {
		t.Fatalf("create generator user: %v", err)
	}

	pool := database.Pool()
	var accountID string
	if err := pool.QueryRow(ctx, `
		INSERT INTO accounts (user_id, name, type, balance_minor)
		VALUES ($1::uuid, 'generator', 'cash', 100000)
		RETURNING id::text
	`, generatorUser).Scan(&accountID); err != nil {
		t.Fatalf("create generator account: %v", err)
	}

	today := date(t, "2026-11-23")

	expenseID := insertGeneratorRecurring(t, ctx, pool, generatorUser, "expense", 1000, accountID, "monthly", "2026-11-23", nil, "2026-11-23", true, nil)
	incomeID := insertGeneratorRecurring(t, ctx, pool, generatorUser, "income", 500, accountID, "weekly", "2026-11-02", nil, "2026-11-22", true, nil)
	endingID := insertGeneratorRecurring(t, ctx, pool, generatorUser, "expense", 200, accountID, "monthly", "2026-11-23", ptr("2026-11-23"), "2026-11-23", true, nil)
	anchorID := insertGeneratorRecurring(t, ctx, pool, generatorUser, "expense", 300, accountID, "monthly", "2026-10-31", nil, "2026-10-31", true, nil)
	inactiveID := insertGeneratorRecurring(t, ctx, pool, generatorUser, "expense", 100, accountID, "monthly", "2026-11-23", nil, "2026-11-23", false, nil)
	deletedAt := time.Now().UTC()
	deletedID := insertGeneratorRecurring(t, ctx, pool, generatorUser, "expense", 100, accountID, "monthly", "2026-11-23", nil, "2026-11-23", true, &deletedAt)

	generator := NewGenerator(pool, discardLogger())
	generated, skipped, err := generator.RunOnce(ctx, today)
	if err != nil {
		t.Fatalf("run once: %v", err)
	}
	if generated != 4 || skipped != 0 {
		t.Fatalf("generated/skipped = %d/%d, want 4/0", generated, skipped)
	}

	if balance := queryGeneratorBalance(t, ctx, pool, accountID); balance != 99000 {
		t.Fatalf("balance = %d, want 99000", balance)
	}

	assertRecurringState(t, ctx, pool, expenseID, "2026-12-23", "2026-11-23", true)
	assertRecurringState(t, ctx, pool, incomeID, "2026-11-29", "2026-11-22", true)
	assertRecurringState(t, ctx, pool, endingID, "2026-12-23", "2026-11-23", false)
	assertRecurringState(t, ctx, pool, anchorID, "2026-11-30", "2026-10-31", true)
	assertRecurringState(t, ctx, pool, inactiveID, "2026-11-23", "", false)
	assertRecurringState(t, ctx, pool, deletedID, "2026-11-23", "", true)

	if count := countGeneratorTx(t, ctx, pool, expenseID); count != 1 {
		t.Fatalf("expense tx count = %d, want 1", count)
	}
	if count := countGeneratorTx(t, ctx, pool, incomeID); count != 1 {
		t.Fatalf("income tx count = %d, want 1", count)
	}
	if count := countGeneratorTx(t, ctx, pool, inactiveID); count != 0 {
		t.Fatalf("inactive tx count = %d, want 0", count)
	}
	if count := countGeneratorTx(t, ctx, pool, deletedID); count != 0 {
		t.Fatalf("deleted tx count = %d, want 0", count)
	}

	// A second pass on the same day must not duplicate generated transactions.
	generated, skipped, err = generator.RunOnce(ctx, today)
	if err != nil {
		t.Fatalf("second run: %v", err)
	}
	if generated != 0 || skipped != 0 {
		t.Fatalf("second generated/skipped = %d/%d, want 0/0", generated, skipped)
	}
	if balance := queryGeneratorBalance(t, ctx, pool, accountID); balance != 99000 {
		t.Fatalf("balance after second run = %d, want 99000", balance)
	}
	if count := countGeneratorTx(t, ctx, pool, expenseID); count != 1 {
		t.Fatalf("expense tx count after second run = %d, want 1", count)
	}

	txType, isRecurring, operationID, occurredOn := queryGeneratorTx(t, ctx, pool, expenseID)
	if txType != "expense" || !isRecurring {
		t.Fatalf("unexpected generated tx: type=%q recurring=%v", txType, isRecurring)
	}
	expectedOperationID := recurringOperationID(expenseID, date(t, "2026-11-23"))
	if operationID != expectedOperationID {
		t.Fatalf("operation_id = %q, want %q", operationID, expectedOperationID)
	}
	if occurredOn != "2026-11-23" {
		t.Fatalf("occurred_on = %q, want 2026-11-23", occurredOn)
	}
}

func insertGeneratorRecurring(
	t *testing.T,
	ctx context.Context,
	pool *pgxpool.Pool,
	userID, txType string,
	amount int64,
	accountID, frequency, startOn string,
	endOn *string,
	nextRunOn string,
	isActive bool,
	deletedAt *time.Time,
) string {
	t.Helper()
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO recurring_tx (
			user_id, type, amount_minor, category, account_id, frequency,
			start_on, end_on, next_run_on, is_active, deleted_at
		)
		VALUES ($1::uuid, $2, $3, 'Test', $4::uuid, $5, $6::date, $7::date, $8::date, $9, $10)
		RETURNING id::text
	`, userID, txType, amount, accountID, frequency, startOn, endOn, nextRunOn, isActive, deletedAt).Scan(&id); err != nil {
		t.Fatalf("insert generator recurring: %v", err)
	}
	return id
}

func queryGeneratorBalance(t *testing.T, ctx context.Context, pool *pgxpool.Pool, accountID string) int64 {
	t.Helper()
	var balance int64
	if err := pool.QueryRow(ctx, `SELECT balance_minor FROM accounts WHERE id = $1::uuid`, accountID).Scan(&balance); err != nil {
		t.Fatalf("read generator balance: %v", err)
	}
	return balance
}

func countGeneratorTx(t *testing.T, ctx context.Context, pool *pgxpool.Pool, recurringID string) int {
	t.Helper()
	var count int
	if err := pool.QueryRow(ctx, `
		SELECT COUNT(*) FROM tx WHERE recurring_id = $1::uuid AND deleted_at IS NULL
	`, recurringID).Scan(&count); err != nil {
		t.Fatalf("count generator tx: %v", err)
	}
	return count
}

func assertRecurringState(t *testing.T, ctx context.Context, pool *pgxpool.Pool, recurringID, wantNext, wantLast string, wantActive bool) {
	t.Helper()
	var (
		next   string
		last   *string
		active bool
	)
	if err := pool.QueryRow(ctx, `
		SELECT to_char(next_run_on, 'YYYY-MM-DD'), to_char(last_run_on, 'YYYY-MM-DD'), is_active
		FROM recurring_tx WHERE id = $1::uuid
	`, recurringID).Scan(&next, &last, &active); err != nil {
		t.Fatalf("read recurring state: %v", err)
	}
	if next != wantNext {
		t.Fatalf("next_run_on = %q, want %q", next, wantNext)
	}
	gotLast := ""
	if last != nil {
		gotLast = *last
	}
	if gotLast != wantLast {
		t.Fatalf("last_run_on = %q, want %q", gotLast, wantLast)
	}
	if active != wantActive {
		t.Fatalf("is_active = %v, want %v", active, wantActive)
	}
}

func queryGeneratorTx(t *testing.T, ctx context.Context, pool *pgxpool.Pool, recurringID string) (string, bool, string, string) {
	t.Helper()
	var (
		txType      string
		isRecurring bool
		operationID string
		occurredOn  string
	)
	if err := pool.QueryRow(ctx, `
		SELECT type, is_recurring, operation_id::text, to_char(occurred_on, 'YYYY-MM-DD')
		FROM tx WHERE recurring_id = $1::uuid AND deleted_at IS NULL
		LIMIT 1
	`, recurringID).Scan(&txType, &isRecurring, &operationID, &occurredOn); err != nil {
		t.Fatalf("read generator tx: %v", err)
	}
	return txType, isRecurring, operationID, occurredOn
}
