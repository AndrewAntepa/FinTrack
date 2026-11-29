package sync

import (
	"context"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/db"
	"github.com/jackc/pgx/v5/pgxpool"
)

const (
	testUserA = "00000000-0000-0000-0000-000000000041"
	testUserB = "00000000-0000-0000-0000-000000000042"
	testDevA  = "00000000-0000-0000-0000-000000000051"
	testDevB  = "00000000-0000-0000-0000-000000000052"
)

func TestSyncPullIntegration(t *testing.T) {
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

		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM device_sync_state WHERE device_id IN ($1::uuid, $2::uuid)`, testDevA, testDevB)
		_, _ = database.Pool().Exec(cleanupCtx, `
			DELETE FROM debt_repayments
			WHERE debt_id IN (SELECT id FROM debts WHERE user_id IN ($1::uuid, $2::uuid))
		`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM debts WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM tx WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM goals WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM budgets WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM recurring_tx WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM favorite_tx WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM user_classification_rules WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `
			DELETE FROM balance_adjustments
			WHERE account_id IN (SELECT id FROM accounts WHERE user_id IN ($1::uuid, $2::uuid))
		`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM accounts WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM devices WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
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
	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO devices (id, user_id, name, platform, token_hash)
		VALUES
			($1::uuid, $3::uuid, 'device-a', 'pc', decode(md5(random()::text) || md5(random()::text), 'hex')),
			($2::uuid, $4::uuid, 'device-b', 'pc', decode(md5(random()::text) || md5(random()::text), 'hex'))
	`, testDevA, testDevB, testUserA, testUserB); err != nil {
		t.Fatalf("create test devices: %v", err)
	}

	service := NewService(database.Pool())
	pool := database.Pool()

	base := time.Now().UTC().Truncate(time.Second).Add(-time.Hour)
	account1 := insertAccount(t, ctx, pool, testUserA, "Cash", base.Add(time.Second))
	account2 := insertAccount(t, ctx, pool, testUserA, "Bank", base.Add(2*time.Second))
	tx1 := insertTx(t, ctx, pool, testUserA, account1, 1000, base.Add(3*time.Second))
	tx2 := insertTx(t, ctx, pool, testUserA, account1, 2000, base.Add(4*time.Second))
	tx3 := insertTx(t, ctx, pool, testUserA, account2, 3000, base.Add(5*time.Second))

	// Full pull from epoch returns all five rows in cursor order.
	full, err := service.Pull(ctx, testUserA, testDevA, PullInput{})
	if err != nil {
		t.Fatalf("full pull: %v", err)
	}
	if len(full.Changes.Accounts) != 2 || len(full.Changes.Transactions) != 3 {
		t.Fatalf("unexpected full pull counts: accounts=%d transactions=%d", len(full.Changes.Accounts), len(full.Changes.Transactions))
	}
	if full.Changes.Accounts[0].ID != account1 || full.Changes.Accounts[1].ID != account2 {
		t.Fatalf("unexpected account order: %+v", full.Changes.Accounts)
	}
	if full.Changes.Transactions[0].ID != tx1 || full.Changes.Transactions[1].ID != tx2 || full.Changes.Transactions[2].ID != tx3 {
		t.Fatalf("unexpected transaction order: %+v", full.Changes.Transactions)
	}
	if full.HasMore || full.RequiresFullResync {
		t.Fatalf("unexpected flags: has_more=%v resync=%v", full.HasMore, full.RequiresFullResync)
	}
	if !full.NextCursor.UpdatedAt.Equal(base.Add(5*time.Second)) || full.NextCursor.ID != tx3 {
		t.Fatalf("unexpected next cursor: %+v", full.NextCursor)
	}

	// device_sync_state is updated after the pull.
	var (
		lastPulledAt time.Time
		lastPulledID string
	)
	if err := pool.QueryRow(ctx, `
		SELECT last_pulled_at, last_pulled_id::text
		FROM device_sync_state
		WHERE device_id = $1::uuid
	`, testDevA).Scan(&lastPulledAt, &lastPulledID); err != nil {
		t.Fatalf("read device sync state: %v", err)
	}
	if !lastPulledAt.Equal(full.NextCursor.UpdatedAt) || lastPulledID != full.NextCursor.ID {
		t.Fatalf("device state = (%v, %s), want (%v, %s)", lastPulledAt, lastPulledID, full.NextCursor.UpdatedAt, full.NextCursor.ID)
	}

	// Pagination: limit=2 over five rows requires three requests.
	cursor := PullInput{Limit: 2}
	page1, err := service.Pull(ctx, testUserA, testDevA, cursor)
	if err != nil {
		t.Fatalf("page 1: %v", err)
	}
	if total(page1.Changes) != 2 || !page1.HasMore {
		t.Fatalf("page 1 = %d rows, has_more=%v", total(page1.Changes), page1.HasMore)
	}
	page2, err := service.Pull(ctx, testUserA, testDevA, PullInput{Since: page1.NextCursor.UpdatedAt, SinceID: page1.NextCursor.ID, Limit: 2})
	if err != nil {
		t.Fatalf("page 2: %v", err)
	}
	if total(page2.Changes) != 2 || !page2.HasMore {
		t.Fatalf("page 2 = %d rows, has_more=%v", total(page2.Changes), page2.HasMore)
	}
	page3, err := service.Pull(ctx, testUserA, testDevA, PullInput{Since: page2.NextCursor.UpdatedAt, SinceID: page2.NextCursor.ID, Limit: 2})
	if err != nil {
		t.Fatalf("page 3: %v", err)
	}
	if total(page3.Changes) != 1 || page3.HasMore {
		t.Fatalf("page 3 = %d rows, has_more=%v", total(page3.Changes), page3.HasMore)
	}

	// Only the row changed after the cursor is returned.
	if _, err := pool.Exec(ctx, `
		UPDATE accounts
		SET name = 'Cash updated', updated_at = $1
		WHERE id = $2::uuid
	`, base.Add(10*time.Second), account1); err != nil {
		t.Fatalf("update account: %v", err)
	}
	afterUpdate, err := service.Pull(ctx, testUserA, testDevA, PullInput{
		Since:   full.NextCursor.UpdatedAt,
		SinceID: full.NextCursor.ID,
	})
	if err != nil {
		t.Fatalf("pull after update: %v", err)
	}
	if len(afterUpdate.Changes.Accounts) != 1 || afterUpdate.Changes.Accounts[0].ID != account1 {
		t.Fatalf("unexpected accounts after update: %+v", afterUpdate.Changes.Accounts)
	}
	if len(afterUpdate.Changes.Transactions) != 0 {
		t.Fatalf("unexpected transactions after update: %+v", afterUpdate.Changes.Transactions)
	}
	if afterUpdate.Changes.Accounts[0].Name != "Cash updated" {
		t.Fatalf("account name = %q", afterUpdate.Changes.Accounts[0].Name)
	}

	// Soft delete produces a tombstone with deleted_at.
	if _, err := pool.Exec(ctx, `
		UPDATE tx
		SET deleted_at = $1, updated_at = $1
		WHERE id = $2::uuid
	`, base.Add(20*time.Second), tx1); err != nil {
		t.Fatalf("soft delete tx: %v", err)
	}
	afterDelete, err := service.Pull(ctx, testUserA, testDevA, PullInput{
		Since:   afterUpdate.NextCursor.UpdatedAt,
		SinceID: afterUpdate.NextCursor.ID,
	})
	if err != nil {
		t.Fatalf("pull after delete: %v", err)
	}
	if len(afterDelete.Changes.Transactions) != 1 || afterDelete.Changes.Transactions[0].ID != tx1 {
		t.Fatalf("unexpected transactions after delete: %+v", afterDelete.Changes.Transactions)
	}
	if afterDelete.Changes.Transactions[0].DeletedAt == nil {
		t.Fatal("tombstone deleted_at = nil, want timestamp")
	}

	// Cross-user isolation: B's account never appears for A.
	accountB := insertAccount(t, ctx, pool, testUserB, "B only", base.Add(30*time.Second))
	otherUser, err := service.Pull(ctx, testUserA, testDevA, PullInput{})
	if err != nil {
		t.Fatalf("cross-user pull: %v", err)
	}
	if total(otherUser.Changes) != 5 {
		t.Fatalf("cross-user pull total = %d, want 5", total(otherUser.Changes))
	}
	for _, account := range otherUser.Changes.Accounts {
		if account.ID == accountB {
			t.Fatalf("cross-user account leaked: %s", accountB)
		}
	}

	// Old cursor requires a full resync.
	oldResync, err := service.Pull(ctx, testUserA, testDevA, PullInput{Since: time.Date(2020, 1, 1, 0, 0, 0, 0, time.UTC)})
	if err != nil {
		t.Fatalf("old cursor pull: %v", err)
	}
	if !oldResync.RequiresFullResync {
		t.Fatal("old cursor requires_full_resync = false, want true")
	}
	if total(oldResync.Changes) != 0 || oldResync.HasMore {
		t.Fatalf("unexpected old cursor payload: %d rows, has_more=%v", total(oldResync.Changes), oldResync.HasMore)
	}

	// Future cursor yields an empty page.
	future, err := service.Pull(ctx, testUserA, testDevA, PullInput{Since: time.Now().UTC().Add(time.Hour)})
	if err != nil {
		t.Fatalf("future cursor pull: %v", err)
	}
	if total(future.Changes) != 0 || future.HasMore || future.RequiresFullResync {
		t.Fatalf("unexpected future cursor result: %+v", future)
	}

	// full_resync_required flag is reported once and then cleared.
	if _, err := pool.Exec(ctx, `UPDATE device_sync_state SET full_resync_required = true WHERE device_id = $1::uuid`, testDevA); err != nil {
		t.Fatalf("set resync flag: %v", err)
	}
	flagged, err := service.Pull(ctx, testUserA, testDevA, PullInput{})
	if err != nil {
		t.Fatalf("flagged pull: %v", err)
	}
	if !flagged.RequiresFullResync || total(flagged.Changes) != 0 {
		t.Fatalf("unexpected flagged result: %+v", flagged)
	}
	var flag bool
	if err := pool.QueryRow(ctx, `SELECT full_resync_required FROM device_sync_state WHERE device_id = $1::uuid`, testDevA).Scan(&flag); err != nil {
		t.Fatalf("read resync flag: %v", err)
	}
	if flag {
		t.Fatal("full_resync_required flag was not cleared")
	}

	// Unknown device is rejected by validation before touching the database.
	if _, err := service.Pull(ctx, testUserA, "not-a-uuid", PullInput{}); err == nil {
		t.Fatal("invalid device id error = nil, want error")
	}
}

func total(changes Changes) int {
	return len(changes.Accounts) +
		len(changes.Transactions) +
		len(changes.Debts) +
		len(changes.DebtRepayments) +
		len(changes.Goals) +
		len(changes.Budgets) +
		len(changes.RecurringTx) +
		len(changes.FavoriteTx) +
		len(changes.UserClassificationRules) +
		len(changes.BalanceAdjustments)
}

func insertAccount(t *testing.T, ctx context.Context, pool *pgxpool.Pool, userID, name string, updatedAt time.Time) string {
	t.Helper()
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO accounts (user_id, name, type, balance_minor, created_at, updated_at)
		VALUES ($1::uuid, $2, 'cash', 1000, $3, $3)
		RETURNING id::text
	`, userID, name, updatedAt).Scan(&id); err != nil {
		t.Fatalf("insert account: %v", err)
	}
	return id
}

func insertTx(t *testing.T, ctx context.Context, pool *pgxpool.Pool, userID, accountID string, amount int64, updatedAt time.Time) string {
	t.Helper()
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, type, amount_minor, category, occurred_on,
			operation_id, created_at, updated_at
		)
		VALUES ($1::uuid, $2::uuid, 'expense', $3, 'Food', '2026-01-01', gen_random_uuid(), $4, $4)
		RETURNING id::text
	`, userID, accountID, amount, updatedAt).Scan(&id); err != nil {
		t.Fatalf("insert tx: %v", err)
	}
	return id
}
