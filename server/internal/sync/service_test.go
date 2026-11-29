package sync

import (
	"testing"
	"time"
)

func TestClampLimit(t *testing.T) {
	if value := clampLimit(0); value != DefaultLimit {
		t.Fatalf("clampLimit(0) = %d, want %d", value, DefaultLimit)
	}
	if value := clampLimit(-5); value != DefaultLimit {
		t.Fatalf("clampLimit(-5) = %d, want %d", value, DefaultLimit)
	}
	if value := clampLimit(10); value != 10 {
		t.Fatalf("clampLimit(10) = %d, want 10", value)
	}
	if value := clampLimit(MaxLimit + 1); value != MaxLimit {
		t.Fatalf("clampLimit(max+1) = %d, want %d", value, MaxLimit)
	}
}

func TestIsFullPullAndResyncWindow(t *testing.T) {
	if !isFullPull(time.Time{}) {
		t.Fatal("zero time should be a full pull")
	}
	if !isFullPull(epoch) {
		t.Fatal("epoch should be a full pull")
	}
	if isFullPull(time.Date(2026, 1, 1, 0, 0, 0, 0, time.UTC)) {
		t.Fatal("current timestamp should not be a full pull")
	}

	now := time.Date(2026, 11, 23, 12, 0, 0, 0, time.UTC)
	// Full pulls bypass the resync window even though epoch is older than it.
	if !isFullPull(epoch) {
		t.Fatal("epoch should be a full pull")
	}
	if !shouldForceResync(now.Add(-181*24*time.Hour), now) {
		t.Fatal("181 days old cursor should force resync")
	}
	if shouldForceResync(now.Add(-179*24*time.Hour), now) {
		t.Fatal("179 days old cursor should not force resync")
	}
}

func TestSortItemsOrdersByUpdatedAtThenID(t *testing.T) {
	base := time.Date(2026, 11, 23, 12, 0, 0, 0, time.UTC)
	items := []changeItem{
		{updatedAt: base.Add(time.Minute), id: "b", payload: AccountChange{ID: "b"}},
		{updatedAt: base, id: "c", payload: AccountChange{ID: "c"}},
		{updatedAt: base, id: "a", payload: AccountChange{ID: "a"}},
	}
	sortItems(items)

	if items[0].id != "a" || items[1].id != "c" || items[2].id != "b" {
		t.Fatalf("unexpected order: %q, %q, %q", items[0].id, items[1].id, items[2].id)
	}
}

func TestBuildChangesGroupsPayloads(t *testing.T) {
	items := []changeItem{
		{payload: AccountChange{ID: "account"}},
		{payload: TransactionChange{ID: "tx"}},
		{payload: DebtChange{ID: "debt"}},
		{payload: DebtRepaymentChange{ID: "repayment"}},
		{payload: GoalChange{ID: "goal"}},
		{payload: BudgetChange{ID: "budget"}},
		{payload: RecurringChange{ID: "recurring"}},
		{payload: FavoriteChange{ID: "favorite"}},
		{payload: RuleChange{ID: "rule"}},
		{payload: AdjustmentChange{ID: "adjustment"}},
	}
	changes := buildChanges(items)

	if len(changes.Accounts) != 1 || changes.Accounts[0].ID != "account" {
		t.Fatalf("accounts = %+v", changes.Accounts)
	}
	if len(changes.Transactions) != 1 || changes.Transactions[0].ID != "tx" {
		t.Fatalf("transactions = %+v", changes.Transactions)
	}
	if len(changes.Debts) != 1 || changes.Debts[0].ID != "debt" {
		t.Fatalf("debts = %+v", changes.Debts)
	}
	if len(changes.DebtRepayments) != 1 || changes.DebtRepayments[0].ID != "repayment" {
		t.Fatalf("debt repayments = %+v", changes.DebtRepayments)
	}
	if len(changes.Goals) != 1 || changes.Goals[0].ID != "goal" {
		t.Fatalf("goals = %+v", changes.Goals)
	}
	if len(changes.Budgets) != 1 || changes.Budgets[0].ID != "budget" {
		t.Fatalf("budgets = %+v", changes.Budgets)
	}
	if len(changes.RecurringTx) != 1 || changes.RecurringTx[0].ID != "recurring" {
		t.Fatalf("recurring = %+v", changes.RecurringTx)
	}
	if len(changes.FavoriteTx) != 1 || changes.FavoriteTx[0].ID != "favorite" {
		t.Fatalf("favorites = %+v", changes.FavoriteTx)
	}
	if len(changes.UserClassificationRules) != 1 || changes.UserClassificationRules[0].ID != "rule" {
		t.Fatalf("rules = %+v", changes.UserClassificationRules)
	}
	if len(changes.BalanceAdjustments) != 1 || changes.BalanceAdjustments[0].ID != "adjustment" {
		t.Fatalf("adjustments = %+v", changes.BalanceAdjustments)
	}
}
