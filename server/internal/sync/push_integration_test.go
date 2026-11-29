package sync

import (
	"context"
	"encoding/json"
	"fmt"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/db"
	"github.com/jackc/pgx/v5/pgxpool"
)

const (
	pushUserA = "00000000-0000-0000-0000-000000000043"
	pushUserB = "00000000-0000-0000-0000-000000000044"
	pushDevA  = "00000000-0000-0000-0000-000000000053"
	pushDevB  = "00000000-0000-0000-0000-000000000054"

	pushAccountID     = "00000000-0000-4000-8000-000000000061"
	pushAccountID2    = "00000000-0000-4000-8000-000000000062"
	pushAccountID3    = "00000000-0000-4000-8000-000000000063"
	pushTxID          = "00000000-0000-4000-8000-000000000064"
	pushMixedID       = "00000000-0000-4000-8000-000000000065"
	pushStaleID       = "00000000-0000-4000-8000-000000000066"
	pushCreateOp      = "00000000-0000-4000-8000-000000000071"
	pushDuplicateOp   = "00000000-0000-4000-8000-000000000072"
	pushIdempotentOp  = "00000000-0000-4000-8000-000000000073"
	pushUpdateOp      = "00000000-0000-4000-8000-000000000074"
	pushConflictOp    = "00000000-0000-4000-8000-000000000075"
	pushDeleteOp      = "00000000-0000-4000-8000-000000000076"
	pushTxOp          = "00000000-0000-4000-8000-000000000077"
	pushUnsupportedOp = "00000000-0000-4000-8000-000000000078"
	pushMixedOp1      = "00000000-0000-4000-8000-000000000079"
	pushMixedOp2      = "00000000-0000-4000-8000-00000000007a"
	pushMixedOp3      = "00000000-0000-4000-8000-00000000007b"
	pushStaleOp       = "00000000-0000-4000-8000-00000000007c"
	pushCrossUserOp   = "00000000-0000-4000-8000-00000000007d"
	pushTxUpdateOp    = "00000000-0000-4000-8000-00000000007e"
	pushTxTypeOp      = "00000000-0000-4000-8000-00000000007f"
	pushTxAccountOp   = "00000000-0000-4000-8000-000000000080"
	pushTxStaleOp     = "00000000-0000-4000-8000-000000000081"
)

func TestSyncPushIntegration(t *testing.T) {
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

	cleanup := func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM sync_operations WHERE device_id IN ($1::uuid, $2::uuid)`, pushDevA, pushDevB)
		_, _ = database.Pool().Exec(cleanupCtx, `
			DELETE FROM audit_log
			WHERE event = 'stale_client_update'
			  AND (details->>'device_id' = $1 OR details->>'device_id' = $2)
		`, pushDevA, pushDevB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM tx WHERE user_id IN ($1::uuid, $2::uuid)`, pushUserA, pushUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM accounts WHERE user_id IN ($1::uuid, $2::uuid)`, pushUserA, pushUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM devices WHERE user_id IN ($1::uuid, $2::uuid)`, pushUserA, pushUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM users WHERE id IN ($1::uuid, $2::uuid)`, pushUserA, pushUserB)
	}
	cleanup()
	t.Cleanup(cleanup)

	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO users (id) VALUES ($1::uuid), ($2::uuid)
		ON CONFLICT (id) DO NOTHING
	`, pushUserA, pushUserB); err != nil {
		t.Fatalf("create test users: %v", err)
	}
	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO devices (id, user_id, name, platform, token_hash)
		VALUES
			($1::uuid, $3::uuid, 'push-a', 'pc', decode(md5(random()::text) || md5(random()::text), 'hex')),
			($2::uuid, $4::uuid, 'push-b', 'pc', decode(md5(random()::text) || md5(random()::text), 'hex'))
	`, pushDevA, pushDevB, pushUserA, pushUserB); err != nil {
		t.Fatalf("create test devices: %v", err)
	}

	service := NewService(database.Pool())
	pool := database.Pool()
	now := time.Now().UTC()

	// 1. Create account.
	result := push(t, ctx, service, pushUserA, pushDevA, opAt(pushCreateOp, "account", "create", nil, now, fmt.Sprintf(
		`{"id":%q,"name":"Wallet","type":"cash"}`, pushAccountID,
	)))
	expectStatus(t, result, statusApplied)
	if result.ServerRevision == nil || *result.ServerRevision != 1 {
		t.Fatalf("create revision = %v, want 1", result.ServerRevision)
	}
	if len(result.ServerEntity) == 0 {
		t.Fatal("create server_entity is empty")
	}
	var created map[string]any
	if err := json.Unmarshal(result.ServerEntity, &created); err != nil {
		t.Fatalf("decode server entity: %v", err)
	}
	if created["name"] != "Wallet" {
		t.Fatalf("created name = %v", created["name"])
	}

	// 2. Creating the same id again conflicts.
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushDuplicateOp, "account", "create", nil, now, fmt.Sprintf(
		`{"id":%q,"name":"Dup","type":"cash"}`, pushAccountID,
	)))
	expectStatus(t, result, statusConflict)

	// 3. Wrong base_revision conflicts for a non-cosmetic field.
	wrongRevision := int64(99)
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushConflictOp, "account", "update", &wrongRevision, now, fmt.Sprintf(
		`{"id":%q,"sort_order":5}`, pushAccountID,
	)))
	expectStatus(t, result, statusConflict)

	// 4. Correct base_revision applies and increments revision.
	base := int64(1)
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushUpdateOp, "account", "update", &base, now, fmt.Sprintf(
		`{"id":%q,"name":"Wallet 2","sort_order":5}`, pushAccountID,
	)))
	expectStatus(t, result, statusApplied)
	if result.ServerRevision == nil || *result.ServerRevision != 2 {
		t.Fatalf("update revision = %v, want 2", result.ServerRevision)
	}

	// 5. Idempotency: a repeated operation_id returns already_applied and does not duplicate.
	createOp := opAt(pushIdempotentOp, "account", "create", nil, now, fmt.Sprintf(
		`{"id":%q,"name":"Idempotent","type":"cash"}`, pushAccountID2,
	))
	first := push(t, ctx, service, pushUserA, pushDevA, createOp)
	expectStatus(t, first, statusApplied)
	second := push(t, ctx, service, pushUserA, pushDevA, createOp)
	expectStatus(t, second, statusAlreadyApplied)
	if second.ServerEntity == nil {
		t.Fatal("already_applied server_entity is nil")
	}
	var count int
	if err := pool.QueryRow(ctx, `SELECT COUNT(*) FROM accounts WHERE id = $1::uuid`, pushAccountID2).Scan(&count); err != nil {
		t.Fatalf("count accounts: %v", err)
	}
	if count != 1 {
		t.Fatalf("account count = %d, want 1", count)
	}
	var syncCount int
	if err := pool.QueryRow(ctx, `SELECT COUNT(*) FROM sync_operations WHERE operation_id = $1::uuid`, pushIdempotentOp).Scan(&syncCount); err != nil {
		t.Fatalf("count sync operations: %v", err)
	}
	if syncCount != 1 {
		t.Fatalf("sync operation count = %d, want 1", syncCount)
	}

	// 6. Transaction create changes the account balance.
	txAccount := insertAccount(t, ctx, pool, pushUserA, "Spending", now)
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushTxOp, "transaction", "create", nil, now, fmt.Sprintf(
		`{"id":%q,"type":"expense","amount_minor":100,"account_id":%q,"category":"Food","occurred_on":"2026-11-23"}`,
		pushTxID, txAccount,
	)))
	expectStatus(t, result, statusApplied)
	if balance := queryBalance(t, ctx, pool, txAccount); balance != 900 {
		t.Fatalf("balance after expense = %d, want 900", balance)
	}

	// 6b. Transaction update accepts amount/type/account and re-applies the balance.
	txBase := int64(1)
	if result.ServerRevision != nil {
		txBase = *result.ServerRevision
	}
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushTxUpdateOp, "transaction", "update", &txBase, now, fmt.Sprintf(
		`{"id":%q,"amount_minor":200,"category":"FoodUpdated"}`, pushTxID,
	)))
	expectStatus(t, result, statusApplied)
	if balance := queryBalance(t, ctx, pool, txAccount); balance != 800 {
		t.Fatalf("balance after amount update = %d, want 800", balance)
	}
	if result.ServerRevision != nil {
		txBase = *result.ServerRevision
	}

	staleBase := txBase - 1
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushTxStaleOp, "transaction", "update", &staleBase, now, fmt.Sprintf(
		`{"id":%q,"amount_minor":999}`, pushTxID,
	)))
	expectStatus(t, result, statusConflict)
	if balance := queryBalance(t, ctx, pool, txAccount); balance != 800 {
		t.Fatalf("balance after stale update = %d, want 800", balance)
	}

	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushTxTypeOp, "transaction", "update", &txBase, now, fmt.Sprintf(
		`{"id":%q,"type":"income"}`, pushTxID,
	)))
	expectStatus(t, result, statusApplied)
	if balance := queryBalance(t, ctx, pool, txAccount); balance != 1200 {
		t.Fatalf("balance after type update = %d, want 1200", balance)
	}
	if result.ServerRevision != nil {
		txBase = *result.ServerRevision
	}

	moveAccount := insertAccount(t, ctx, pool, pushUserA, "Move", now)
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushTxAccountOp, "transaction", "update", &txBase, now, fmt.Sprintf(
		`{"id":%q,"account_id":%q}`, pushTxID, moveAccount,
	)))
	expectStatus(t, result, statusApplied)
	if balance := queryBalance(t, ctx, pool, txAccount); balance != 1000 {
		t.Fatalf("old account balance = %d, want 1000", balance)
	}
	if balance := queryBalance(t, ctx, pool, moveAccount); balance != 1200 {
		t.Fatalf("new account balance = %d, want 1200", balance)
	}

	// 7. Unknown entity is reported and not applied.
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushUnsupportedOp, "unknown_entity", "create", nil, now, `{}`))
	expectRejected(t, result, "unknown_entity")

	// 8. Cross-user account reference is rejected.
	foreignAccount := insertAccount(t, ctx, pool, pushUserB, "Foreign", now)
	crossOp := opAt(pushCrossUserOp, "transaction", "create", nil, now, fmt.Sprintf(
		`{"type":"expense","amount_minor":50,"account_id":%q,"category":"Food","occurred_on":"2026-11-23"}`,
		foreignAccount,
	))
	result = push(t, ctx, service, pushUserA, pushDevA, crossOp)
	expectStatus(t, result, statusRejected)
	if result.Error == nil || *result.Error != "account_not_found" {
		t.Fatalf("cross-user error = %v, want account_not_found", result.Error)
	}

	// 9. Mixed batch keeps per-operation statuses in order.
	batch := []PushOperation{
		opAt(pushMixedOp1, "account", "create", nil, now, fmt.Sprintf(
			`{"id":%q,"name":"Mixed","type":"cash"}`, pushMixedID,
		)),
		opAt(pushMixedOp2, "account", "update", &wrongRevision, now, fmt.Sprintf(
			`{"id":%q,"sort_order":1}`, pushAccountID2,
		)),
		opAt(pushMixedOp3, "unknown_entity", "create", nil, now, `{}`),
	}
	batchResult, err := service.Push(ctx, pushUserA, pushDevA, batch)
	if err != nil {
		t.Fatalf("mixed push: %v", err)
	}
	if len(batchResult.Results) != 3 {
		t.Fatalf("mixed results = %d, want 3", len(batchResult.Results))
	}
	wantStatuses := []string{statusApplied, statusConflict, statusRejected}
	for i, want := range wantStatuses {
		if batchResult.Results[i].Status != want {
			t.Fatalf("mixed result[%d] status = %q, want %q", i, batchResult.Results[i].Status, want)
		}
	}

	// 10. Stale client_updated_at is applied and audited.
	staleAt := now.Add(-40 * 24 * time.Hour)
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushStaleOp, "account", "create", nil, staleAt, fmt.Sprintf(
		`{"id":%q,"name":"Stale","type":"cash"}`, pushStaleID,
	)))
	expectStatus(t, result, statusApplied)
	var staleAudit int
	if err := pool.QueryRow(ctx, `
		SELECT COUNT(*) FROM audit_log
		WHERE event = 'stale_client_update' AND details->>'operation_id' = $1
	`, pushStaleOp).Scan(&staleAudit); err != nil {
		t.Fatalf("count stale audit: %v", err)
	}
	if staleAudit != 1 {
		t.Fatalf("stale audit count = %d, want 1", staleAudit)
	}

	// 11. Delete soft-deletes the entity.
	deleteBase := int64(2)
	result = push(t, ctx, service, pushUserA, pushDevA, opAt(pushDeleteOp, "account", "delete", &deleteBase, now, fmt.Sprintf(
		`{"id":%q}`, pushAccountID,
	)))
	expectStatus(t, result, statusApplied)
	var deletedAt *time.Time
	if err := pool.QueryRow(ctx, `SELECT deleted_at FROM accounts WHERE id = $1::uuid`, pushAccountID).Scan(&deletedAt); err != nil {
		t.Fatalf("read deleted account: %v", err)
	}
	if deletedAt == nil {
		t.Fatal("account deleted_at = nil, want timestamp")
	}
}

func push(t *testing.T, ctx context.Context, service *Service, userID, deviceID string, operation PushOperation) OperationResult {
	t.Helper()
	result, err := service.Push(ctx, userID, deviceID, []PushOperation{operation})
	if err != nil {
		t.Fatalf("push %s: %v", operation.OperationID, err)
	}
	if len(result.Results) != 1 {
		t.Fatalf("results = %d, want 1", len(result.Results))
	}
	return result.Results[0]
}

func opAt(operationID, entity, action string, base *int64, clientUpdatedAt time.Time, data string) PushOperation {
	return PushOperation{
		OperationID:     operationID,
		Entity:          entity,
		Action:          action,
		BaseRevision:    base,
		ClientUpdatedAt: clientUpdatedAt.Format(time.RFC3339),
		Data:            json.RawMessage(data),
	}
}

func expectStatus(t *testing.T, result OperationResult, want string) {
	t.Helper()
	if result.Status != want {
		t.Fatalf("status = %q, want %q (error=%v message=%v)", result.Status, want, result.Error, result.Message)
	}
}

func queryBalance(t *testing.T, ctx context.Context, pool *pgxpool.Pool, accountID string) int64 {
	t.Helper()
	var balance int64
	if err := pool.QueryRow(ctx, `SELECT balance_minor FROM accounts WHERE id = $1::uuid`, accountID).Scan(&balance); err != nil {
		t.Fatalf("read balance: %v", err)
	}
	return balance
}

// TestSyncPushCrudEntitiesIntegration exercises the remaining entities with a
// create -> update -> delete cycle.
func TestSyncPushCrudEntitiesIntegration(t *testing.T) {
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

	cleanup := func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM sync_operations WHERE device_id = $1::uuid`, pushDevA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM debt_repayments WHERE debt_id IN (SELECT id FROM debts WHERE user_id = $1::uuid)`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM debts WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM goals WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM budgets WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM recurring_tx WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM favorite_tx WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM user_classification_rules WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM categories WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM tx WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM accounts WHERE user_id = $1::uuid`, pushUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM devices WHERE id = $1::uuid`, pushDevA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM users WHERE id = $1::uuid`, pushUserA)
	}
	cleanup()
	t.Cleanup(cleanup)

	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO users (id) VALUES ($1::uuid) ON CONFLICT (id) DO NOTHING
	`, pushUserA); err != nil {
		t.Fatalf("create test user: %v", err)
	}
	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO devices (id, user_id, name, platform, token_hash)
		VALUES ($1::uuid, $2::uuid, 'push-crud', 'pc', decode(md5(random()::text) || md5(random()::text), 'hex'))
	`, pushDevA, pushUserA); err != nil {
		t.Fatalf("create test device: %v", err)
	}

	service := NewService(database.Pool())
	pool := database.Pool()
	now := time.Now().UTC()
	account := insertAccount(t, ctx, pool, pushUserA, "Crud", now)

	cases := []struct {
		entity string
		create string
		update string
	}{
		{
			entity: "budget",
			create: `{"category":"Food","limit_minor":10000}`,
			update: `{"category":"Food 2","warning_threshold_percent":90}`,
		},
		{
			entity: "recurring_tx",
			create: fmt.Sprintf(`{"type":"expense","amount_minor":1000,"category":"Rent","account_id":%q,"frequency":"monthly","start_on":"2026-12-01"}`, account),
			update: `{"amount_minor":2000,"frequency":"weekly"}`,
		},
		{
			entity: "favorite_tx",
			create: fmt.Sprintf(`{"name":"Coffee","type":"expense","amount_minor":300,"category":"Food","account_id":%q}`, account),
			update: `{"name":"Coffee 2"}`,
		},
		{
			entity: "goal",
			create: `{"name":"Trip","target_amount_minor":100000}`,
			update: `{"description":"summer"}`,
		},
		{
			entity: "debt",
			create: `{"counterparty":"Alice","direction":"i_owe","original_amount_minor":5000}`,
			update: `{"description":"loan"}`,
		},
		{
			entity: "classification_rule",
			create: `{"pattern":"coffee","category":"Food","spending_type":"wants"}`,
			update: `{"pattern":"tea","spending_type":"regular"}`,
		},
		{
			entity: "category",
			create: `{"name":"Coffee","type":"expense","icon":"☕","color":"#E67700","sort_order":2}`,
			update: `{"name":"Coffee 2","icon":"🥤"}`,
		},
	}

	opIndex := 200
	for _, testCase := range cases {
		opIndex++
		created := push(t, ctx, service, pushUserA, pushDevA, opAt(testOperationID(opIndex), testCase.entity, "create", nil, now, testCase.create))
		expectStatus(t, created, statusApplied)
		if created.ServerRevision == nil || *created.ServerRevision != 1 {
			t.Fatalf("%s create revision = %v, want 1", testCase.entity, created.ServerRevision)
		}
		entityID := entityIDFrom(t, created.ServerEntity)

		baseOne := int64(1)
		updateData := fmt.Sprintf(`{"id":%q,%s`, entityID, strings.TrimPrefix(testCase.update, "{"))
		opIndex++
		updated := push(t, ctx, service, pushUserA, pushDevA, opAt(testOperationID(opIndex), testCase.entity, "update", &baseOne, now, updateData))
		expectStatus(t, updated, statusApplied)
		if updated.ServerRevision == nil || *updated.ServerRevision != 2 {
			t.Fatalf("%s update revision = %v, want 2", testCase.entity, updated.ServerRevision)
		}

		baseTwo := int64(2)
		opIndex++
		deleted := push(t, ctx, service, pushUserA, pushDevA, opAt(testOperationID(opIndex), testCase.entity, "delete", &baseTwo, now, fmt.Sprintf(`{"id":%q}`, entityID)))
		expectStatus(t, deleted, statusApplied)
	}
}

func testOperationID(index int) string {
	return fmt.Sprintf("00000000-0000-4000-8000-%012d", index)
}

func entityIDFrom(t *testing.T, raw json.RawMessage) string {
	t.Helper()
	var entity struct {
		ID string `json:"id"`
	}
	if err := json.Unmarshal(raw, &entity); err != nil {
		t.Fatalf("decode server entity: %v", err)
	}
	if entity.ID == "" {
		t.Fatalf("server entity id is empty: %s", string(raw))
	}
	return entity.ID
}

const (
	compositeUserA = "00000000-0000-0000-0000-000000000045"
	compositeDevA  = "00000000-0000-0000-0000-000000000055"
)

func TestSyncPushCompositeIntegration(t *testing.T) {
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

	cleanup := func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM sync_operations WHERE device_id = $1::uuid`, compositeDevA)
		_, _ = database.Pool().Exec(cleanupCtx, `
			DELETE FROM debt_repayments
			WHERE debt_id IN (SELECT id FROM debts WHERE user_id = $1::uuid)
		`, compositeUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM tx WHERE user_id = $1::uuid`, compositeUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM debts WHERE user_id = $1::uuid`, compositeUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM goals WHERE user_id = $1::uuid`, compositeUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `
			DELETE FROM balance_adjustments
			WHERE account_id IN (SELECT id FROM accounts WHERE user_id = $1::uuid)
		`, compositeUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM accounts WHERE user_id = $1::uuid`, compositeUserA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM devices WHERE id = $1::uuid`, compositeDevA)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM users WHERE id = $1::uuid`, compositeUserA)
	}
	cleanup()
	t.Cleanup(cleanup)

	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO users (id) VALUES ($1::uuid) ON CONFLICT (id) DO NOTHING
	`, compositeUserA); err != nil {
		t.Fatalf("create test user: %v", err)
	}
	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO devices (id, user_id, name, platform, token_hash)
		VALUES ($1::uuid, $2::uuid, 'push-composite', 'pc', decode(md5(random()::text) || md5(random()::text), 'hex'))
	`, compositeDevA, compositeUserA); err != nil {
		t.Fatalf("create test device: %v", err)
	}

	service := NewService(database.Pool())
	pool := database.Pool()
	now := time.Now().UTC()

	fromAccount := insertCompositeAccount(t, ctx, pool, compositeUserA, "From", "cash", 100000)
	toAccount := insertCompositeAccount(t, ctx, pool, compositeUserA, "To", "cash", 1000)
	creditAccount := insertCompositeAccount(t, ctx, pool, compositeUserA, "Credit", "credit_card", 50000)
	goalInitialID := insertCompositeGoal(t, ctx, pool, compositeUserA, "Initial", 100000, 0)
	goalDepositID := insertCompositeGoal(t, ctx, pool, compositeUserA, "Deposit", 100000, 0)
	goalWithdrawID := insertCompositeGoal(t, ctx, pool, compositeUserA, "Withdraw", 100000, 40000)
	debtID := insertCompositeDebt(t, ctx, pool, compositeUserA, "Alice", "i_owe", 10000)

	compositeOp := func(index int, entity string, data func(operationID string) string) PushOperation {
		operationID := testOperationID(index)
		return opAt(operationID, entity, "create", nil, now, data(operationID))
	}

	// 1. Transfer.
	result := push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(300, "transfer", func(operationID string) string {
		return fmt.Sprintf(`{"from_account_id":%q,"to_account_id":%q,"amount_minor":10000,"occurred_on":"2026-11-23","operation_id":%q}`,
			fromAccount, toAccount, operationID)
	}))
	expectStatus(t, result, statusApplied)
	if result.ServerEntity == nil {
		t.Fatal("transfer server_entity is nil")
	}
	expectBalance(t, ctx, pool, fromAccount, 90000)
	expectBalance(t, ctx, pool, toAccount, 11000)
	if count := countTxByGroup(t, ctx, pool, testOperationID(300)); count != 2 {
		t.Fatalf("transfer tx count = %d, want 2", count)
	}

	// 2. Transfer with insufficient funds.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(301, "transfer", func(operationID string) string {
		return fmt.Sprintf(`{"from_account_id":%q,"to_account_id":%q,"amount_minor":200000,"occurred_on":"2026-11-23","operation_id":%q}`,
			fromAccount, toAccount, operationID)
	}))
	expectRejected(t, result, "insufficient_funds")
	expectBalance(t, ctx, pool, fromAccount, 90000)
	expectBalance(t, ctx, pool, toAccount, 11000)

	// 3. Credit card payment.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(302, "credit_payment", func(operationID string) string {
		return fmt.Sprintf(`{"from_account_id":%q,"credit_account_id":%q,"amount_minor":20000,"occurred_on":"2026-11-23","operation_id":%q}`,
			fromAccount, creditAccount, operationID)
	}))
	expectStatus(t, result, statusApplied)
	expectBalance(t, ctx, pool, fromAccount, 70000)
	expectBalance(t, ctx, pool, creditAccount, 30000)

	// 4. Credit card overpayment.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(303, "credit_payment", func(operationID string) string {
		return fmt.Sprintf(`{"from_account_id":%q,"credit_account_id":%q,"amount_minor":999999,"occurred_on":"2026-11-23","operation_id":%q}`,
			fromAccount, creditAccount, operationID)
	}))
	expectRejected(t, result, "overpayment")
	expectBalance(t, ctx, pool, fromAccount, 70000)
	expectBalance(t, ctx, pool, creditAccount, 30000)

	// 5. Debt repayment.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(304, "debt_repayment", func(operationID string) string {
		return fmt.Sprintf(`{"debt_id":%q,"account_id":%q,"amount_minor":3000,"occurred_on":"2026-11-23","operation_id":%q}`,
			debtID, fromAccount, operationID)
	}))
	expectStatus(t, result, statusApplied)
	expectBalance(t, ctx, pool, fromAccount, 67000)
	if remaining := queryDebtRemaining(t, ctx, pool, debtID); remaining != 7000 {
		t.Fatalf("debt remaining = %d, want 7000", remaining)
	}

	// 6. Goal initial.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(305, "goal_initial", func(operationID string) string {
		return fmt.Sprintf(`{"goal_id":%q,"from_account_id":%q,"amount_minor":10000,"occurred_on":"2026-11-23","operation_id":%q}`,
			goalInitialID, fromAccount, operationID)
	}))
	expectStatus(t, result, statusApplied)
	expectBalance(t, ctx, pool, fromAccount, 57000)
	expectGoalSaved(t, ctx, pool, goalInitialID, 10000)

	// 7. A second goal_initial is rejected.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(306, "goal_initial", func(operationID string) string {
		return fmt.Sprintf(`{"goal_id":%q,"from_account_id":%q,"amount_minor":1,"occurred_on":"2026-11-23","operation_id":%q}`,
			goalInitialID, fromAccount, operationID)
	}))
	expectRejected(t, result, "goal_initial_exists")
	expectGoalSaved(t, ctx, pool, goalInitialID, 10000)

	// 8. Goal deposit.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(307, "goal_deposit", func(operationID string) string {
		return fmt.Sprintf(`{"goal_id":%q,"account_id":%q,"amount_minor":5000,"occurred_on":"2026-11-23","operation_id":%q}`,
			goalDepositID, fromAccount, operationID)
	}))
	expectStatus(t, result, statusApplied)
	expectBalance(t, ctx, pool, fromAccount, 52000)
	expectGoalSaved(t, ctx, pool, goalDepositID, 5000)

	// 9. Goal withdrawal.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(308, "goal_withdraw", func(operationID string) string {
		return fmt.Sprintf(`{"goal_id":%q,"account_id":%q,"amount_minor":15000,"occurred_on":"2026-11-23","operation_id":%q}`,
			goalWithdrawID, fromAccount, operationID)
	}))
	expectStatus(t, result, statusApplied)
	expectBalance(t, ctx, pool, fromAccount, 67000)
	expectGoalSaved(t, ctx, pool, goalWithdrawID, 25000)

	// 10. Withdrawal larger than the saved amount.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(309, "goal_withdraw", func(operationID string) string {
		return fmt.Sprintf(`{"goal_id":%q,"account_id":%q,"amount_minor":999999,"occurred_on":"2026-11-23","operation_id":%q}`,
			goalWithdrawID, fromAccount, operationID)
	}))
	expectRejected(t, result, "insufficient_savings")
	expectGoalSaved(t, ctx, pool, goalWithdrawID, 25000)

	// 11. Balance adjustment.
	result = push(t, ctx, service, compositeUserA, compositeDevA, compositeOp(310, "balance_adjustment", func(operationID string) string {
		return fmt.Sprintf(`{"account_id":%q,"amount_minor":1234,"reason":"correction","operation_id":%q}`,
			fromAccount, operationID)
	}))
	expectStatus(t, result, statusApplied)
	expectBalance(t, ctx, pool, fromAccount, 68234)

	// 12. Idempotent transfer.
	idempotentStartsAt := queryBalance(t, ctx, pool, fromAccount)
	idempotentEndsAt := queryBalance(t, ctx, pool, toAccount)
	transferOp := compositeOp(311, "transfer", func(operationID string) string {
		return fmt.Sprintf(`{"from_account_id":%q,"to_account_id":%q,"amount_minor":1000,"occurred_on":"2026-11-23","operation_id":%q}`,
			fromAccount, toAccount, operationID)
	})
	first := push(t, ctx, service, compositeUserA, compositeDevA, transferOp)
	expectStatus(t, first, statusApplied)
	second := push(t, ctx, service, compositeUserA, compositeDevA, transferOp)
	expectStatus(t, second, statusAlreadyApplied)
	expectBalance(t, ctx, pool, fromAccount, idempotentStartsAt-1000)
	expectBalance(t, ctx, pool, toAccount, idempotentEndsAt+1000)
	if count := countTxByGroup(t, ctx, pool, testOperationID(311)); count != 2 {
		t.Fatalf("idempotent transfer tx count = %d, want 2", count)
	}

	// 13. operation_id mismatch.
	mismatchedOp := opAt(testOperationID(312), "transfer", "create", nil, now, fmt.Sprintf(
		`{"from_account_id":%q,"to_account_id":%q,"amount_minor":100,"occurred_on":"2026-11-23","operation_id":%q}`,
		fromAccount, toAccount, testOperationID(313),
	))
	result = push(t, ctx, service, compositeUserA, compositeDevA, mismatchedOp)
	expectRejected(t, result, "operation_id_mismatch")

	// 14. base_revision is not allowed for composite operations.
	base := int64(1)
	baseOp := opAt(testOperationID(314), "transfer", "create", &base, now, fmt.Sprintf(
		`{"from_account_id":%q,"to_account_id":%q,"amount_minor":100,"occurred_on":"2026-11-23","operation_id":%q}`,
		fromAccount, toAccount, testOperationID(314),
	))
	result = push(t, ctx, service, compositeUserA, compositeDevA, baseOp)
	expectRejected(t, result, "base_revision_not_allowed")

	// 15. Mixed batch.
	beforeBatchFrom := queryBalance(t, ctx, pool, fromAccount)
	batch := []PushOperation{
		opAt(testOperationID(315), "account", "create", nil, now, `{"name":"Batch","type":"cash"}`),
		compositeOp(316, "transfer", func(operationID string) string {
			return fmt.Sprintf(`{"from_account_id":%q,"to_account_id":%q,"amount_minor":500,"occurred_on":"2026-11-23","operation_id":%q}`,
				fromAccount, toAccount, operationID)
		}),
		compositeOp(317, "transfer", func(operationID string) string {
			return fmt.Sprintf(`{"from_account_id":%q,"to_account_id":%q,"amount_minor":999999,"occurred_on":"2026-11-23","operation_id":%q}`,
				fromAccount, toAccount, operationID)
		}),
	}
	batchResult, err := service.Push(ctx, compositeUserA, compositeDevA, batch)
	if err != nil {
		t.Fatalf("mixed composite batch: %v", err)
	}
	wantStatuses := []string{statusApplied, statusApplied, statusRejected}
	for i, want := range wantStatuses {
		if batchResult.Results[i].Status != want {
			t.Fatalf("mixed result[%d] status = %q, want %q", i, batchResult.Results[i].Status, want)
		}
	}
	expectBalance(t, ctx, pool, fromAccount, beforeBatchFrom-500)
}

func insertCompositeAccount(t *testing.T, ctx context.Context, pool *pgxpool.Pool, userID, name, accountType string, balance int64) string {
	t.Helper()
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO accounts (user_id, name, type, balance_minor)
		VALUES ($1::uuid, $2, $3, $4)
		RETURNING id::text
	`, userID, name, accountType, balance).Scan(&id); err != nil {
		t.Fatalf("insert composite account: %v", err)
	}
	return id
}

func insertCompositeGoal(t *testing.T, ctx context.Context, pool *pgxpool.Pool, userID, name string, target, saved int64) string {
	t.Helper()
	status := "active"
	if saved >= target {
		status = "completed"
	}
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO goals (user_id, name, target_amount_minor, saved_amount_minor, status)
		VALUES ($1::uuid, $2, $3, $4, $5)
		RETURNING id::text
	`, userID, name, target, saved, status).Scan(&id); err != nil {
		t.Fatalf("insert composite goal: %v", err)
	}
	return id
}

func insertCompositeDebt(t *testing.T, ctx context.Context, pool *pgxpool.Pool, userID, counterparty, direction string, amount int64) string {
	t.Helper()
	var id string
	if err := pool.QueryRow(ctx, `
		INSERT INTO debts (user_id, counterparty, direction, original_amount_minor, remaining_amount_minor)
		VALUES ($1::uuid, $2, $3, $4, $4)
		RETURNING id::text
	`, userID, counterparty, direction, amount).Scan(&id); err != nil {
		t.Fatalf("insert composite debt: %v", err)
	}
	return id
}

func expectRejected(t *testing.T, result OperationResult, code string) {
	t.Helper()
	if result.Status != statusRejected {
		t.Fatalf("status = %q, want rejected (error=%v)", result.Status, result.Error)
	}
	if result.Error == nil || *result.Error != code {
		t.Fatalf("error = %v, want %q", result.Error, code)
	}
}

func expectBalance(t *testing.T, ctx context.Context, pool *pgxpool.Pool, accountID string, want int64) {
	t.Helper()
	if got := queryBalance(t, ctx, pool, accountID); got != want {
		t.Fatalf("balance = %d, want %d", got, want)
	}
}

func expectGoalSaved(t *testing.T, ctx context.Context, pool *pgxpool.Pool, goalID string, want int64) {
	t.Helper()
	var saved int64
	if err := pool.QueryRow(ctx, `SELECT saved_amount_minor FROM goals WHERE id = $1::uuid`, goalID).Scan(&saved); err != nil {
		t.Fatalf("read goal saved: %v", err)
	}
	if saved != want {
		t.Fatalf("goal saved = %d, want %d", saved, want)
	}
}

func queryDebtRemaining(t *testing.T, ctx context.Context, pool *pgxpool.Pool, debtID string) int64 {
	t.Helper()
	var remaining int64
	if err := pool.QueryRow(ctx, `SELECT remaining_amount_minor FROM debts WHERE id = $1::uuid`, debtID).Scan(&remaining); err != nil {
		t.Fatalf("read debt remaining: %v", err)
	}
	return remaining
}

func countTxByGroup(t *testing.T, ctx context.Context, pool *pgxpool.Pool, groupID string) int {
	t.Helper()
	var count int
	if err := pool.QueryRow(ctx, `
		SELECT COUNT(*) FROM tx WHERE op_group_id = $1::uuid AND deleted_at IS NULL
	`, groupID).Scan(&count); err != nil {
		t.Fatalf("count tx by group: %v", err)
	}
	return count
}
