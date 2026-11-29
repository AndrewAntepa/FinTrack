package sync

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"os"
	"reflect"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/db"
	"github.com/andrew/fintrack/server/internal/recurring"
	"github.com/jackc/pgx/v5/pgxpool"
)

const (
	e2eUser    = "00000000-0000-0000-0000-000000000046"
	e2eAndroid = "00000000-0000-0000-0000-000000000056"
	e2ePC      = "00000000-0000-0000-0000-000000000057"

	e2eCashID           = "00000000-0000-4000-8000-000000000081"
	e2eBankID           = "00000000-0000-4000-8000-000000000082"
	e2eBudgetID         = "00000000-0000-4000-8000-000000000083"
	e2eDebtID           = "00000000-0000-4000-8000-000000000084"
	e2eGoalID           = "00000000-0000-4000-8000-000000000085"
	e2eConflictBudgetID = "00000000-0000-4000-8000-000000000086"
	e2eExpenseID        = "00000000-0000-4000-8000-000000000087"
	e2eIdempotentTxID   = "00000000-0000-4000-8000-000000000088"
	e2eRecurringID      = "00000000-0000-4000-8000-000000000089"
)

func TestSyncE2E(t *testing.T) {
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
	pool := database.Pool()

	cleanup := func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM device_sync_state WHERE device_id IN ($1::uuid, $2::uuid)`, e2eAndroid, e2ePC)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM sync_operations WHERE device_id IN ($1::uuid, $2::uuid)`, e2eAndroid, e2ePC)
		_, _ = pool.Exec(cleanupCtx, `
			DELETE FROM debt_repayments
			WHERE debt_id IN (SELECT id FROM debts WHERE user_id = $1::uuid)
		`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM tx WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM debts WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM goals WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM budgets WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM recurring_tx WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM favorite_tx WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM user_classification_rules WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `
			DELETE FROM balance_adjustments
			WHERE account_id IN (SELECT id FROM accounts WHERE user_id = $1::uuid)
		`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM accounts WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM devices WHERE user_id = $1::uuid`, e2eUser)
		_, _ = pool.Exec(cleanupCtx, `DELETE FROM users WHERE id = $1::uuid`, e2eUser)
	}
	cleanup()
	t.Cleanup(cleanup)

	if _, err := pool.Exec(ctx, `
		INSERT INTO users (id) VALUES ($1::uuid) ON CONFLICT (id) DO NOTHING
	`, e2eUser); err != nil {
		t.Fatalf("create e2e user: %v", err)
	}
	if _, err := pool.Exec(ctx, `
		INSERT INTO devices (id, user_id, name, platform, token_hash)
		VALUES
			($1::uuid, $3::uuid, 'e2e-android', 'android', decode(md5(random()::text) || md5(random()::text), 'hex')),
			($2::uuid, $3::uuid, 'e2e-pc', 'pc', decode(md5(random()::text) || md5(random()::text), 'hex'))
	`, e2eAndroid, e2ePC, e2eUser); err != nil {
		t.Fatalf("create e2e devices: %v", err)
	}

	service := NewService(pool)
	logger := slog.New(slog.NewTextHandler(io.Discard, nil))
	now := time.Now().UTC()
	seq := 500

	newOp := func(entity, action string, base *int64, data func(operationID string) string) PushOperation {
		seq++
		operationID := e2eOperationID(seq)
		return opAt(operationID, entity, action, base, now, data(operationID))
	}
	pushBatch := func(device string, operations []PushOperation) []OperationResult {
		t.Helper()
		result, err := service.Push(ctx, e2eUser, device, operations)
		if err != nil {
			t.Fatalf("push batch: %v", err)
		}
		return result.Results
	}
	expectApplied := func(results []OperationResult) {
		t.Helper()
		for _, result := range results {
			expectStatus(t, result, statusApplied)
		}
	}

	pcModel := newE2EModel()
	var pcCursor, androidCursor Cursor

	// 1-2. Android creates the base entities.
	results := pushBatch(e2eAndroid, []PushOperation{
		newOp("account", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"name":"Cash","type":"cash"}`, e2eCashID)
		}),
		newOp("budget", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"category":"Food","limit_minor":10000}`, e2eBudgetID)
		}),
		newOp("debt", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"counterparty":"Alice","direction":"i_owe","original_amount_minor":5000}`, e2eDebtID)
		}),
		newOp("goal", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"name":"Trip","target_amount_minor":50000}`, e2eGoalID)
		}),
	})
	expectApplied(results)

	// 3. PC full pull sees the four entities.
	pcPull := e2ePull(t, ctx, service, e2ePC, PullInput{})
	pcModel.apply(pcPull.Changes)
	pcCursor = pcPull.NextCursor
	if len(pcPull.Changes.Accounts) != 1 || len(pcPull.Changes.Budgets) != 1 ||
		len(pcPull.Changes.Debts) != 1 || len(pcPull.Changes.Goals) != 1 {
		t.Fatalf("unexpected initial pull: %+v", e2eCounts(pcPull.Changes))
	}

	// 4. Android creates a bank account, funds cash, spends, transfers and deposits into the goal.
	results = pushBatch(e2eAndroid, []PushOperation{
		newOp("account", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"name":"Bank","type":"bank"}`, e2eBankID)
		}),
		newOp("balance_adjustment", "create", nil, func(operationID string) string {
			return fmt.Sprintf(`{"account_id":%q,"amount_minor":10000,"reason":"funding","operation_id":%q}`, e2eCashID, operationID)
		}),
		newOp("transaction", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"type":"expense","amount_minor":5000,"account_id":%q,"category":"Food","occurred_on":"2026-11-23"}`, e2eExpenseID, e2eCashID)
		}),
		newOp("transfer", "create", nil, func(operationID string) string {
			return fmt.Sprintf(`{"from_account_id":%q,"to_account_id":%q,"amount_minor":1000,"occurred_on":"2026-11-23","operation_id":%q}`, e2eCashID, e2eBankID, operationID)
		}),
		newOp("goal_deposit", "create", nil, func(operationID string) string {
			return fmt.Sprintf(`{"goal_id":%q,"account_id":%q,"amount_minor":500,"occurred_on":"2026-11-23","operation_id":%q}`, e2eGoalID, e2eCashID, operationID)
		}),
	})
	expectApplied(results)

	e2eExpectBalance(t, ctx, pool, e2eCashID, 3500)
	e2eExpectBalance(t, ctx, pool, e2eBankID, 1000)
	e2eExpectGoalSaved(t, ctx, pool, e2eGoalID, 500)

	// 5. PC incremental pull sees the new transactions, balances and goal changes.
	pcPull = e2ePullCursor(t, ctx, service, e2ePC, pcCursor)
	pcModel.apply(pcPull.Changes)
	pcCursor = pcPull.NextCursor
	if len(pcPull.Changes.Transactions) != 4 {
		t.Fatalf("transactions after step 4 = %d, want 4", len(pcPull.Changes.Transactions))
	}
	if len(pcPull.Changes.BalanceAdjustments) != 1 {
		t.Fatalf("balance adjustments = %d, want 1", len(pcPull.Changes.BalanceAdjustments))
	}
	cash, ok := e2eFindAccount(pcPull.Changes, e2eCashID)
	if !ok || cash.BalanceMinor != 3500 {
		t.Fatalf("cash account = %+v, want balance 3500", cash)
	}
	bank, ok := e2eFindAccount(pcPull.Changes, e2eBankID)
	if !ok || bank.BalanceMinor != 1000 {
		t.Fatalf("bank account = %+v, want balance 1000", bank)
	}
	goal, ok := e2eFindGoal(pcPull.Changes, e2eGoalID)
	if !ok || goal.SavedAmountMinor != 500 {
		t.Fatalf("goal = %+v, want saved 500", goal)
	}

	// 6-7. Budget update is visible to PC.
	baseOne := int64(1)
	results = pushBatch(e2eAndroid, []PushOperation{
		newOp("budget", "update", &baseOne, func(string) string {
			return fmt.Sprintf(`{"id":%q,"limit_minor":25000}`, e2eBudgetID)
		}),
	})
	expectApplied(results)

	pcPull = e2ePullCursor(t, ctx, service, e2ePC, pcCursor)
	pcModel.apply(pcPull.Changes)
	pcCursor = pcPull.NextCursor
	budget, ok := e2eFindBudget(pcPull.Changes, e2eBudgetID)
	if !ok || budget.Revision != 2 || budget.LimitMinor != 25000 {
		t.Fatalf("budget after update = %+v", budget)
	}

	// 8-9. Soft-deleted expense arrives as a tombstone.
	results = pushBatch(e2eAndroid, []PushOperation{
		newOp("transaction", "delete", &baseOne, func(string) string {
			return fmt.Sprintf(`{"id":%q}`, e2eExpenseID)
		}),
	})
	expectApplied(results)

	pcPull = e2ePullCursor(t, ctx, service, e2ePC, pcCursor)
	pcModel.apply(pcPull.Changes)
	pcCursor = pcPull.NextCursor
	deletedTx, ok := e2eFindTransaction(pcPull.Changes, e2eExpenseID)
	if !ok || deletedTx.DeletedAt == nil {
		t.Fatalf("deleted transaction tombstone = %+v", deletedTx)
	}

	// Conflict scenario: both devices pull the same revision, Android wins.
	results = pushBatch(e2eAndroid, []PushOperation{
		newOp("budget", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"category":"Conflict","limit_minor":5000}`, e2eConflictBudgetID)
		}),
	})
	expectApplied(results)

	pcPull = e2ePullCursor(t, ctx, service, e2ePC, pcCursor)
	pcModel.apply(pcPull.Changes)
	pcCursor = pcPull.NextCursor
	androidPull := e2ePullCursor(t, ctx, service, e2eAndroid, androidCursor)
	androidCursor = androidPull.NextCursor

	results = pushBatch(e2eAndroid, []PushOperation{
		newOp("budget", "update", &baseOne, func(string) string {
			return fmt.Sprintf(`{"id":%q,"limit_minor":6000}`, e2eConflictBudgetID)
		}),
	})
	expectApplied(results)

	results = pushBatch(e2ePC, []PushOperation{
		newOp("budget", "update", &baseOne, func(string) string {
			return fmt.Sprintf(`{"id":%q,"limit_minor":7000}`, e2eConflictBudgetID)
		}),
	})
	if len(results) != 1 || results[0].Status != statusConflict {
		t.Fatalf("PC conflicting update = %+v, want conflict", results)
	}

	pcPull = e2ePullCursor(t, ctx, service, e2ePC, pcCursor)
	pcModel.apply(pcPull.Changes)
	pcCursor = pcPull.NextCursor
	conflictBudget, ok := e2eFindBudget(pcPull.Changes, e2eConflictBudgetID)
	if !ok || conflictBudget.Revision != 2 || conflictBudget.LimitMinor != 6000 {
		t.Fatalf("conflict budget after pull = %+v", conflictBudget)
	}

	// Idempotency: replaying the same batch must not duplicate transactions.
	txCountBefore := e2eCountTx(t, ctx, pool)
	idempotentBatch := []PushOperation{
		newOp("transaction", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"type":"expense","amount_minor":100,"account_id":%q,"category":"Food","occurred_on":"2026-11-23"}`, e2eIdempotentTxID, e2eCashID)
		}),
		newOp("transfer", "create", nil, func(operationID string) string {
			return fmt.Sprintf(`{"from_account_id":%q,"to_account_id":%q,"amount_minor":200,"occurred_on":"2026-11-23","operation_id":%q}`, e2eCashID, e2eBankID, operationID)
		}),
		newOp("goal_deposit", "create", nil, func(operationID string) string {
			return fmt.Sprintf(`{"goal_id":%q,"account_id":%q,"amount_minor":300,"occurred_on":"2026-11-23","operation_id":%q}`, e2eGoalID, e2eCashID, operationID)
		}),
	}
	expectApplied(pushBatch(e2eAndroid, idempotentBatch))
	txCountAfterFirst := e2eCountTx(t, ctx, pool)
	if txCountAfterFirst != txCountBefore+4 {
		t.Fatalf("tx count after first idempotent batch = %d, want %d", txCountAfterFirst, txCountBefore+4)
	}

	for _, result := range pushBatch(e2eAndroid, idempotentBatch) {
		expectStatus(t, result, statusAlreadyApplied)
	}
	if txCountAfterSecond := e2eCountTx(t, ctx, pool); txCountAfterSecond != txCountAfterFirst {
		t.Fatalf("tx count after replay = %d, want %d", txCountAfterSecond, txCountAfterFirst)
	}

	pcPull = e2ePullCursor(t, ctx, service, e2ePC, pcCursor)
	pcModel.apply(pcPull.Changes)
	pcCursor = pcPull.NextCursor

	// requires_full_resync for a cursor older than 180 days.
	oldPull, err := service.Pull(ctx, e2eUser, e2ePC, PullInput{Since: now.Add(-200 * 24 * time.Hour)})
	if err != nil {
		t.Fatalf("old cursor pull: %v", err)
	}
	if !oldPull.RequiresFullResync || e2eTotal(oldPull.Changes) != 0 {
		t.Fatalf("old cursor = requires_full_resync %v, changes %d", oldPull.RequiresFullResync, e2eTotal(oldPull.Changes))
	}

	fullPull := e2ePull(t, ctx, service, e2ePC, PullInput{})
	if fullPull.RequiresFullResync || e2eTotal(fullPull.Changes) == 0 {
		t.Fatalf("full pull did not return data: %+v", e2eCounts(fullPull.Changes))
	}
	pcModel.apply(fullPull.Changes)
	pcCursor = fullPull.NextCursor

	// Recurring generation is visible to both devices exactly once.
	today := now.Format("2006-01-02")
	results = pushBatch(e2eAndroid, []PushOperation{
		newOp("recurring_tx", "create", nil, func(string) string {
			return fmt.Sprintf(`{"id":%q,"type":"expense","amount_minor":700,"category":"Rent","account_id":%q,"frequency":"monthly","start_on":%q}`, e2eRecurringID, e2eCashID, today)
		}),
	})
	expectApplied(results)

	generator := recurring.NewGenerator(pool, logger)
	generated, _, err := generator.RunOnce(ctx, now)
	if err != nil {
		t.Fatalf("run recurring: %v", err)
	}
	if generated < 1 {
		t.Fatalf("generated = %d, want at least 1", generated)
	}
	recurringTxID, isRecurring, recurringID := e2eRecurringTx(t, ctx, pool)
	if !isRecurring || recurringID != e2eRecurringID {
		t.Fatalf("unexpected recurring tx: id=%s recurring=%v recurring_id=%s", recurringTxID, isRecurring, recurringID)
	}

	pcPull = e2ePullCursor(t, ctx, service, e2ePC, pcCursor)
	pcModel.apply(pcPull.Changes)
	pcCursor = pcPull.NextCursor
	if _, ok := e2eFindTransaction(pcPull.Changes, recurringTxID); !ok {
		t.Fatalf("PC did not receive recurring tx %s", recurringTxID)
	}

	androidPull = e2ePullCursor(t, ctx, service, e2eAndroid, androidCursor)
	androidCursor = androidPull.NextCursor
	if _, ok := e2eFindTransaction(androidPull.Changes, recurringTxID); !ok {
		t.Fatalf("Android did not receive recurring tx %s", recurringTxID)
	}
	if count := e2eCountRecurringTx(t, ctx, pool); count != 1 {
		t.Fatalf("recurring tx count = %d, want 1", count)
	}

	// 10. The model assembled from incremental pulls matches a full snapshot.
	finalPull := e2ePullCursor(t, ctx, service, e2ePC, pcCursor)
	pcModel.apply(finalPull.Changes)

	snapshot := e2ePull(t, ctx, service, e2ePC, PullInput{})
	serverModel := newE2EModel()
	serverModel.apply(snapshot.Changes)

	if !reflect.DeepEqual(pcModel, serverModel) {
		t.Fatalf("PC model differs from server snapshot: local=%+v server=%+v", pcModel.counts(), serverModel.counts())
	}
}

type e2eModel struct {
	accounts          map[string]AccountChange
	transactions      map[string]TransactionChange
	debts             map[string]DebtChange
	debtRepayments    map[string]DebtRepaymentChange
	goals             map[string]GoalChange
	budgets           map[string]BudgetChange
	recurringTx       map[string]RecurringChange
	favoriteTx        map[string]FavoriteChange
	classification    map[string]RuleChange
	balanceAdjustment map[string]AdjustmentChange
}

func newE2EModel() *e2eModel {
	return &e2eModel{
		accounts:          map[string]AccountChange{},
		transactions:      map[string]TransactionChange{},
		debts:             map[string]DebtChange{},
		debtRepayments:    map[string]DebtRepaymentChange{},
		goals:             map[string]GoalChange{},
		budgets:           map[string]BudgetChange{},
		recurringTx:       map[string]RecurringChange{},
		favoriteTx:        map[string]FavoriteChange{},
		classification:    map[string]RuleChange{},
		balanceAdjustment: map[string]AdjustmentChange{},
	}
}

func (m *e2eModel) apply(changes Changes) {
	for _, item := range changes.Accounts {
		m.accounts[item.ID] = item
	}
	for _, item := range changes.Transactions {
		m.transactions[item.ID] = item
	}
	for _, item := range changes.Debts {
		m.debts[item.ID] = item
	}
	for _, item := range changes.DebtRepayments {
		m.debtRepayments[item.ID] = item
	}
	for _, item := range changes.Goals {
		m.goals[item.ID] = item
	}
	for _, item := range changes.Budgets {
		m.budgets[item.ID] = item
	}
	for _, item := range changes.RecurringTx {
		m.recurringTx[item.ID] = item
	}
	for _, item := range changes.FavoriteTx {
		m.favoriteTx[item.ID] = item
	}
	for _, item := range changes.UserClassificationRules {
		m.classification[item.ID] = item
	}
	for _, item := range changes.BalanceAdjustments {
		m.balanceAdjustment[item.ID] = item
	}
}

func (m *e2eModel) counts() map[string]int {
	return map[string]int{
		"accounts":        len(m.accounts),
		"transactions":    len(m.transactions),
		"debts":           len(m.debts),
		"debt_repayments": len(m.debtRepayments),
		"goals":           len(m.goals),
		"budgets":         len(m.budgets),
		"recurring_tx":    len(m.recurringTx),
		"favorite_tx":     len(m.favoriteTx),
		"rules":           len(m.classification),
		"adjustments":     len(m.balanceAdjustment),
	}
}

func e2eOperationID(seq int) string {
	return fmt.Sprintf("00000000-0000-4000-8000-%012d", seq)
}

func e2ePull(t *testing.T, ctx context.Context, service *Service, deviceID string, input PullInput) PullResult {
	t.Helper()
	result, err := service.Pull(ctx, e2eUser, deviceID, input)
	if err != nil {
		t.Fatalf("pull: %v", err)
	}
	return result
}

func e2ePullCursor(t *testing.T, ctx context.Context, service *Service, deviceID string, cursor Cursor) PullResult {
	t.Helper()
	return e2ePull(t, ctx, service, deviceID, PullInput{Since: cursor.UpdatedAt, SinceID: cursor.ID})
}

func e2eTotal(changes Changes) int {
	return len(changes.Accounts) + len(changes.Transactions) + len(changes.Debts) +
		len(changes.DebtRepayments) + len(changes.Goals) + len(changes.Budgets) +
		len(changes.RecurringTx) + len(changes.FavoriteTx) +
		len(changes.UserClassificationRules) + len(changes.BalanceAdjustments)
}

func e2eCounts(changes Changes) map[string]int {
	return map[string]int{
		"accounts":     len(changes.Accounts),
		"transactions": len(changes.Transactions),
		"debts":        len(changes.Debts),
		"goals":        len(changes.Goals),
		"budgets":      len(changes.Budgets),
		"recurring":    len(changes.RecurringTx),
		"adjustments":  len(changes.BalanceAdjustments),
	}
}

func e2eFindAccount(changes Changes, id string) (AccountChange, bool) {
	for _, item := range changes.Accounts {
		if item.ID == id {
			return item, true
		}
	}
	return AccountChange{}, false
}

func e2eFindBudget(changes Changes, id string) (BudgetChange, bool) {
	for _, item := range changes.Budgets {
		if item.ID == id {
			return item, true
		}
	}
	return BudgetChange{}, false
}

func e2eFindGoal(changes Changes, id string) (GoalChange, bool) {
	for _, item := range changes.Goals {
		if item.ID == id {
			return item, true
		}
	}
	return GoalChange{}, false
}

func e2eFindTransaction(changes Changes, id string) (TransactionChange, bool) {
	for _, item := range changes.Transactions {
		if item.ID == id {
			return item, true
		}
	}
	return TransactionChange{}, false
}

func e2eExpectBalance(t *testing.T, ctx context.Context, pool *pgxpool.Pool, accountID string, want int64) {
	t.Helper()
	var balance int64
	if err := pool.QueryRow(ctx, `SELECT balance_minor FROM accounts WHERE id = $1::uuid`, accountID).Scan(&balance); err != nil {
		t.Fatalf("read balance: %v", err)
	}
	if balance != want {
		t.Fatalf("account %s balance = %d, want %d", accountID, balance, want)
	}
}

func e2eExpectGoalSaved(t *testing.T, ctx context.Context, pool *pgxpool.Pool, goalID string, want int64) {
	t.Helper()
	var saved int64
	if err := pool.QueryRow(ctx, `SELECT saved_amount_minor FROM goals WHERE id = $1::uuid`, goalID).Scan(&saved); err != nil {
		t.Fatalf("read goal saved: %v", err)
	}
	if saved != want {
		t.Fatalf("goal %s saved = %d, want %d", goalID, saved, want)
	}
}

func e2eCountTx(t *testing.T, ctx context.Context, pool *pgxpool.Pool) int {
	t.Helper()
	var count int
	if err := pool.QueryRow(ctx, `SELECT COUNT(*) FROM tx WHERE user_id = $1::uuid`, e2eUser).Scan(&count); err != nil {
		t.Fatalf("count tx: %v", err)
	}
	return count
}

func e2eRecurringTx(t *testing.T, ctx context.Context, pool *pgxpool.Pool) (string, bool, string) {
	t.Helper()
	var (
		id          string
		isRecurring bool
		recurringID string
	)
	if err := pool.QueryRow(ctx, `
		SELECT id::text, is_recurring, recurring_id::text
		FROM tx WHERE recurring_id = $1::uuid AND deleted_at IS NULL LIMIT 1
	`, e2eRecurringID).Scan(&id, &isRecurring, &recurringID); err != nil {
		t.Fatalf("read recurring tx: %v", err)
	}
	return id, isRecurring, recurringID
}

func e2eCountRecurringTx(t *testing.T, ctx context.Context, pool *pgxpool.Pool) int {
	t.Helper()
	var count int
	if err := pool.QueryRow(ctx, `
		SELECT COUNT(*) FROM tx WHERE recurring_id = $1::uuid AND deleted_at IS NULL
	`, e2eRecurringID).Scan(&count); err != nil {
		t.Fatalf("count recurring tx: %v", err)
	}
	return count
}
