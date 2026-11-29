package ai

import (
	"encoding/json"
	"errors"
	"strings"
	"testing"
	"time"
)

func fixedNow() time.Time {
	return time.Date(2026, time.November, 29, 12, 0, 0, 0, time.UTC)
}

func TestResolvePeriod(t *testing.T) {
	tests := []struct {
		name     string
		input    PeriodInput
		wantFrom string
		wantTo   string
		wantDays int
	}{
		{
			name:     "this month",
			input:    PeriodInput{Type: "this_month"},
			wantFrom: "2026-11-01",
			wantTo:   "2026-11-29",
			wantDays: 29,
		},
		{
			name:     "last month",
			input:    PeriodInput{Type: "last_month"},
			wantFrom: "2026-10-01",
			wantTo:   "2026-10-31",
			wantDays: 31,
		},
		{
			name:     "last 3 months",
			input:    PeriodInput{Type: "last_3_months"},
			wantFrom: "2026-09-01",
			wantTo:   "2026-11-29",
			wantDays: 90,
		},
		{
			name:     "last 6 months",
			input:    PeriodInput{Type: "last_6_months"},
			wantFrom: "2026-06-01",
			wantTo:   "2026-11-29",
			wantDays: 182,
		},
		{
			name:     "year",
			input:    PeriodInput{Type: "year"},
			wantFrom: "2026-01-01",
			wantTo:   "2026-11-29",
			wantDays: 333,
		},
		{
			name:     "custom",
			input:    PeriodInput{Type: "custom", From: "2026-01-01", To: "2026-01-31"},
			wantFrom: "2026-01-01",
			wantTo:   "2026-01-31",
			wantDays: 31,
		},
		{
			name:     "default is this month",
			input:    PeriodInput{},
			wantFrom: "2026-11-01",
			wantTo:   "2026-11-29",
			wantDays: 29,
		},
	}

	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			period, err := resolvePeriod(test.input, fixedNow())
			if err != nil {
				t.Fatalf("resolvePeriod() error = %v", err)
			}
			if period.From != test.wantFrom || period.To != test.wantTo || period.Days != test.wantDays {
				t.Fatalf("period = %+v, want %s..%s (%d days)",
					period.Period, test.wantFrom, test.wantTo, test.wantDays)
			}
		})
	}
}

func TestResolvePeriodUsesLocalCalendarDate(t *testing.T) {
	// 29 Nov 00:30 in UTC+8 is still 28 Nov in UTC. The period must include 29 Nov.
	local := time.FixedZone("UTC+8", 8*60*60)
	now := time.Date(2026, time.November, 29, 0, 30, 0, 0, local)

	month, err := resolvePeriod(PeriodInput{Type: "this_month"}, now)
	if err != nil {
		t.Fatalf("resolvePeriod(this_month) error = %v", err)
	}
	if month.From != "2026-11-01" || month.To != "2026-11-29" || month.Days != 29 {
		t.Fatalf("this_month = %+v, want 2026-11-01..2026-11-29 (29 days)", month.Period)
	}

	threeMonths, err := resolvePeriod(PeriodInput{Type: "last_3_months"}, now)
	if err != nil {
		t.Fatalf("resolvePeriod(last_3_months) error = %v", err)
	}
	if threeMonths.From != "2026-09-01" || threeMonths.To != "2026-11-29" {
		t.Fatalf("last_3_months = %+v, want 2026-09-01..2026-11-29", threeMonths.Period)
	}
}

func TestSnapshotTimeFallbackForScratchUTC(t *testing.T) {
	// The scratch API image has no tzdata: time.Local is UTC while the host and
	// clients are UTC+8.
	utcNow := time.Date(2026, time.November, 28, 16, 30, 0, 0, time.UTC)

	got := snapshotTime(utcNow, time.UTC, true)
	if got.Format("2006-01-02") != "2026-11-29" {
		t.Fatalf("snapshot date = %s, want 2026-11-29", got.Format("2006-01-02"))
	}
}

func TestSnapshotTimeRespectsExplicitUTC(t *testing.T) {
	utcNow := time.Date(2026, time.November, 28, 16, 30, 0, 0, time.UTC)

	got := snapshotTime(utcNow, time.UTC, false)
	if got.Format("2006-01-02") != "2026-11-28" {
		t.Fatalf("snapshot date = %s, want 2026-11-28", got.Format("2006-01-02"))
	}
}

func TestResolvePeriodRejectsInvalidInput(t *testing.T) {
	tests := []PeriodInput{
		{Type: "yesterday"},
		{Type: "custom", From: "2026-02-01", To: "2026-01-01"},
		{Type: "custom", From: "2024-01-01", To: "2026-06-01"},
		{Type: "custom", From: "not-a-date", To: "2026-01-01"},
		{Type: "custom", From: "2026-01-01"},
	}

	for _, input := range tests {
		if _, err := resolvePeriod(input, fixedNow()); !errors.Is(err, ErrInvalidPeriod) {
			t.Fatalf("resolvePeriod(%+v) error = %v, want ErrInvalidPeriod", input, err)
		}
	}
}

func TestBuildSummary(t *testing.T) {
	summary := buildSummary(100000, 40000, 10)
	if summary.NetMinor != 60000 || summary.SavingsRatePct != 60 || summary.AvgDailyExpenseMinor != 4000 {
		t.Fatalf("unexpected summary: %+v", summary)
	}

	noIncome := buildSummary(0, 1000, 3)
	if noIncome.SavingsRatePct != 0 || noIncome.NetMinor != -1000 {
		t.Fatalf("unexpected zero-income summary: %+v", noIncome)
	}
}

func TestBuildCategoriesWithMonthOverMonth(t *testing.T) {
	current := []categoryTotal{
		{Category: "Food", ExpenseMinor: 15000, TxCount: 2},
		{Category: "Transport", ExpenseMinor: 5000, TxCount: 1},
	}
	previous := map[string]int64{"Food": 10000}

	categories := buildCategories(current, previous, 20000, 5)
	if len(categories) != 2 {
		t.Fatalf("categories = %d, want 2", len(categories))
	}
	if categories[0].Category != "Food" || categories[0].SharePct != 75 ||
		categories[0].MomChangePct != 50 || categories[0].TxCount != 2 {
		t.Fatalf("unexpected Food category: %+v", categories[0])
	}
	if categories[1].Category != "Transport" || categories[1].SharePct != 25 ||
		categories[1].MomChangePct != 0 {
		t.Fatalf("unexpected Transport category: %+v", categories[1])
	}
}

func TestBuildCategoriesAppliesLimit(t *testing.T) {
	current := []categoryTotal{
		{Category: "A", ExpenseMinor: 10},
		{Category: "B", ExpenseMinor: 9},
		{Category: "C", ExpenseMinor: 8},
	}
	if got := buildCategories(current, nil, 27, 2); len(got) != 2 {
		t.Fatalf("len(categories) = %d, want 2", len(got))
	}
}

func TestBuildSpendingTypes(t *testing.T) {
	types := buildSpendingTypes(map[string]int64{
		"necessary": 10000,
		"wants":     5000,
		"impulsive": 5000,
	}, 20000)

	if types.NecessaryMinor != 10000 || types.WantsMinor != 5000 ||
		types.ImpulsiveMinor != 5000 || types.RegularMinor != 0 {
		t.Fatalf("unexpected amounts: %+v", types)
	}
	if types.NecessaryPct != 50 || types.WantsPct != 25 ||
		types.ImpulsivePct != 25 || types.RegularPct != 0 {
		t.Fatalf("unexpected shares: %+v", types)
	}
}

func TestBuildBudgets(t *testing.T) {
	budgets := buildBudgets([]budgetRow{
		{Category: "Food", LimitMinor: 15000, SpentMinor: 15000},
		{Category: "Fun", LimitMinor: 10000, SpentMinor: 2500},
	})

	if !budgets[0].IsOver || budgets[0].Pct != 100 {
		t.Fatalf("unexpected over-budget row: %+v", budgets[0])
	}
	if budgets[1].IsOver || budgets[1].Pct != 25 {
		t.Fatalf("unexpected normal budget row: %+v", budgets[1])
	}
}

func TestNormalizeRecurring(t *testing.T) {
	total, count := normalizeRecurring([]recurringRow{
		{AmountMinor: 1000, Frequency: "monthly"},
		{AmountMinor: 100, Frequency: "weekly"},
		{AmountMinor: 10, Frequency: "daily"},
		{AmountMinor: 1200, Frequency: "yearly"},
	})

	if count != 4 {
		t.Fatalf("count = %d, want 4", count)
	}
	if total != 1833 {
		t.Fatalf("monthly total = %d, want 1833", total)
	}
}

func TestBuildNetWorth(t *testing.T) {
	netWorth := buildNetWorth(100000, 20000, 10000)
	if netWorth.TotalMinor != 80000 || netWorth.FreeMinor != 90000 ||
		netWorth.ReservedMinor != 10000 {
		t.Fatalf("unexpected net worth: %+v", netWorth)
	}

	negative := buildNetWorth(5000, 0, 10000)
	if negative.FreeMinor != 0 {
		t.Fatalf("free = %d, want 0", negative.FreeMinor)
	}
}

func TestBuildForecast(t *testing.T) {
	forecast := buildForecast(90000, 20000, 10, 20, 5000)
	if forecast.AvgDailyMinor != 2000 {
		t.Fatalf("avg daily = %d, want 2000", forecast.AvgDailyMinor)
	}
	if forecast.EndOfMonthMinor != 45000 {
		t.Fatalf("end of month = %d, want 45000", forecast.EndOfMonthMinor)
	}
	if forecast.DaysLeft != 20 {
		t.Fatalf("days left = %d, want 20", forecast.DaysLeft)
	}
}

func TestBuildAnomalies(t *testing.T) {
	date := time.Date(2026, time.November, 10, 0, 0, 0, 0, time.UTC)
	candidates := []anomalyCandidate{
		{Category: "Food", AmountMinor: 10000, AvgMinor: 4000, OccurredOn: date},
		{Category: "Fun", AmountMinor: 5000, AvgMinor: 0, OccurredOn: date},
		{Category: "Transport", AmountMinor: 3000, AvgMinor: 1000, OccurredOn: date},
	}

	anomalies := buildAnomalies(candidates, 5)
	if len(anomalies) != 2 {
		t.Fatalf("anomalies = %d, want 2", len(anomalies))
	}
	if anomalies[0].AvgCategoryMinor != 4000 || anomalies[0].Ratio != 2.5 ||
		anomalies[0].OccurredOn != "2026-11-10" {
		t.Fatalf("unexpected anomaly: %+v", anomalies[0])
	}
}

func TestSnapshotToJSONIsCompactAndOmitsNote(t *testing.T) {
	note := "secret note"
	snapshot := Snapshot{
		Period:  Period{Type: "this_month", From: "2026-11-01", To: "2026-11-29", Days: 29},
		Summary: Summary{IncomeMinor: 100000, ExpenseMinor: 40000, NetMinor: 60000},
		Categories: []CategorySnapshot{
			{Category: "Food", ExpenseMinor: 30000, SharePct: 75, MomChangePct: 30},
		},
		Budgets: []BudgetSnapshot{
			{Category: "Food", LimitMinor: 10000, SpentMinor: 8500, Pct: 85},
		},
		Recurring: RecurringSnapshot{MonthlyTotalMinor: 1500, ItemsCount: 2},
		NetWorth:  NetWorthSnapshot{TotalMinor: 50000, FreeMinor: 200000, ReservedMinor: 50000},
		Anomalies: []AnomalySnapshot{
			{Category: "Food", AmountMinor: 10000, AvgCategoryMinor: 4000, Ratio: 2.5, OccurredOn: "2026-11-15"},
		},
		TopExpense: &TopExpenseSnapshot{
			AmountMinor: 10000,
			Category:    "Food",
			OccurredOn:  "2026-11-10",
			Note:        &note,
		},
	}

	payload, err := SnapshotToJSON(snapshot)
	if err != nil {
		t.Fatalf("SnapshotToJSON() error = %v", err)
	}
	if len(payload) > maxSnapshotJSONBytes {
		t.Fatalf("payload = %d bytes, want <= %d", len(payload), maxSnapshotJSONBytes)
	}
	if strings.Contains(string(payload), "secret note") || strings.Contains(string(payload), `"note"`) {
		t.Fatalf("payload leaks note: %s", payload)
	}
	if strings.Contains(string(payload), "_minor") {
		t.Fatalf("payload exposes minor units: %s", payload)
	}

	var decoded map[string]any
	if err := json.Unmarshal(payload, &decoded); err != nil {
		t.Fatalf("decode payload: %v", err)
	}
	if decoded["period"] == nil || decoded["summary"] == nil {
		t.Fatalf("missing core fields: %s", payload)
	}
	summary, ok := decoded["summary"].(map[string]any)
	if !ok {
		t.Fatalf("summary is not an object: %s", payload)
	}
	if summary["income_rub"] != float64(1000) || summary["expense_rub"] != float64(400) ||
		summary["net_rub"] != float64(600) {
		t.Fatalf("unexpected summary: %+v", summary)
	}
	categories, ok := decoded["categories"].([]any)
	if !ok || len(categories) != 1 {
		t.Fatalf("unexpected categories: %s", payload)
	}
	category, _ := categories[0].(map[string]any)
	if category["expense_rub"] != float64(300) {
		t.Fatalf("category expense = %v, want 300", category["expense_rub"])
	}
	top, _ := decoded["top_expense"].(map[string]any)
	if top["amount_rub"] != float64(100) {
		t.Fatalf("top expense = %v, want 100", top["amount_rub"])
	}
	if !strings.Contains(string(payload), `"income_rub":1000.00`) {
		t.Fatalf("expected two-decimal rubles in payload: %s", payload)
	}
	insights, ok := decoded["insights"].([]any)
	if !ok || len(insights) < 5 {
		t.Fatalf("unexpected insights: %s", payload)
	}
	joined := ""
	for _, insight := range insights {
		joined += insight.(string) + "\n"
	}
	for _, expected := range []string{
		"Больше всего вы тратите на Food",
		"Расходы на Food выросли на 30%",
		"Бюджет Food использован на 85%",
		"Необычно крупная трата",
		"Самая крупная операция",
		"Регулярные расходы",
	} {
		if !strings.Contains(joined, expected) {
			t.Fatalf("insights %q do not contain %q", joined, expected)
		}
	}
}
