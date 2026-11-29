package ai

import (
	"encoding/json"
	"fmt"
	"strconv"
	"time"
)

const (
	maxSnapshotJSONBytes = 4096
	maxInsights          = 8
)

// rubles marshals as a JSON number with exactly two decimal places. The model
// sees rubles, never the internal minor units.
type rubles float64

func (r rubles) MarshalJSON() ([]byte, error) {
	return []byte(strconv.FormatFloat(float64(r), 'f', 2, 64)), nil
}

func toRubles(minor int64) rubles {
	return rubles(float64(minor) / 100.0)
}

type modelSnapshot struct {
	Period        Period             `json:"period"`
	Summary       modelSummary       `json:"summary"`
	Insights      []string           `json:"insights"`
	Categories    []modelCategory    `json:"categories"`
	SpendingTypes modelSpendingTypes `json:"spending_types"`
	Budgets       []modelBudget      `json:"budgets"`
	Recurring     modelRecurring     `json:"recurring"`
	Goals         []modelGoal        `json:"goals"`
	Debts         modelDebts         `json:"debts"`
	NetWorth      modelNetWorth      `json:"net_worth"`
	Forecast      modelForecast      `json:"forecast"`
	Anomalies     []modelAnomaly     `json:"anomalies"`
	TopExpense    *modelTopExpense   `json:"top_expense,omitempty"`
}

type modelSummary struct {
	IncomeRub          rubles  `json:"income_rub"`
	ExpenseRub         rubles  `json:"expense_rub"`
	NetRub             rubles  `json:"net_rub"`
	SavingsRatePct     float64 `json:"savings_rate_pct"`
	AvgDailyExpenseRub rubles  `json:"avg_daily_expense_rub"`
}

type modelCategory struct {
	Category     string  `json:"category"`
	ExpenseRub   rubles  `json:"expense_rub"`
	SharePct     float64 `json:"share_pct"`
	TxCount      int64   `json:"tx_count"`
	MomChangePct float64 `json:"mom_change_pct"`
}

type modelSpendingTypes struct {
	NecessaryRub rubles  `json:"necessary_rub"`
	WantsRub     rubles  `json:"wants_rub"`
	ImpulsiveRub rubles  `json:"impulsive_rub"`
	RegularRub   rubles  `json:"regular_rub"`
	NecessaryPct float64 `json:"necessary_pct"`
	WantsPct     float64 `json:"wants_pct"`
	ImpulsivePct float64 `json:"impulsive_pct"`
	RegularPct   float64 `json:"regular_pct"`
}

type modelBudget struct {
	Category string  `json:"category"`
	LimitRub rubles  `json:"limit_rub"`
	SpentRub rubles  `json:"spent_rub"`
	Pct      float64 `json:"pct"`
	IsOver   bool    `json:"is_over"`
}

type modelRecurring struct {
	MonthlyTotalRub rubles `json:"monthly_total_rub"`
	ItemsCount      int    `json:"items_count"`
}

type modelGoal struct {
	Name         string  `json:"name"`
	TargetRub    rubles  `json:"target_rub"`
	SavedRub     rubles  `json:"saved_rub"`
	RemainingRub rubles  `json:"remaining_rub"`
	TargetOn     *string `json:"target_on,omitempty"`
	Priority     string  `json:"priority"`
	Status       string  `json:"status"`
}

type modelDebts struct {
	IOweRub     rubles `json:"i_owe_rub"`
	OwedToMeRub rubles `json:"owed_to_me_rub"`
	ActiveCount int    `json:"active_count"`
}

type modelNetWorth struct {
	TotalRub    rubles `json:"total_rub"`
	FreeRub     rubles `json:"free_rub"`
	ReservedRub rubles `json:"reserved_rub"`
}

type modelForecast struct {
	EndOfMonthRub rubles `json:"end_of_month_rub"`
	AvgDailyRub   rubles `json:"avg_daily_rub"`
	DaysLeft      int    `json:"days_left"`
}

type modelAnomaly struct {
	Category       string  `json:"category"`
	AmountRub      rubles  `json:"amount_rub"`
	AvgCategoryRub rubles  `json:"avg_category_rub"`
	Ratio          float64 `json:"ratio"`
	OccurredOn     string  `json:"occurred_on"`
}

type modelTopExpense struct {
	AmountRub  rubles `json:"amount_rub"`
	Category   string `json:"category"`
	OccurredOn string `json:"occurred_on"`
}

// SnapshotToJSON returns a compact model-facing JSON payload. All monetary
// values are converted from minor units to rubles and renamed to *_rub. It
// never includes transaction notes, ids or counterparties.
func SnapshotToJSON(snapshot Snapshot) ([]byte, error) {
	compact := toModelSnapshot(snapshot, maxCategories, maxBudgetsForModel, maxGoalsForModel, maxAnomalies, maxInsights)
	payload, err := json.Marshal(compact)
	if err != nil {
		return nil, fmt.Errorf("encode snapshot: %w", err)
	}
	if len(payload) <= maxSnapshotJSONBytes {
		return payload, nil
	}

	// Extremely long category/goal names: trim the lists and try again.
	compact = toModelSnapshot(snapshot, 3, 3, 3, 3, 4)
	payload, err = json.Marshal(compact)
	if err != nil {
		return nil, fmt.Errorf("encode snapshot: %w", err)
	}
	if len(payload) > maxSnapshotJSONBytes {
		return nil, fmt.Errorf("snapshot exceeds %d bytes", maxSnapshotJSONBytes)
	}
	return payload, nil
}

func toModelSnapshot(snapshot Snapshot, categoryLimit, budgetLimit, goalLimit, anomalyLimit, insightLimit int) modelSnapshot {
	categories := limitSlice(snapshot.Categories, categoryLimit)
	modelCategories := make([]modelCategory, 0, len(categories))
	for _, item := range categories {
		modelCategories = append(modelCategories, modelCategory{
			Category:     item.Category,
			ExpenseRub:   toRubles(item.ExpenseMinor),
			SharePct:     item.SharePct,
			TxCount:      item.TxCount,
			MomChangePct: item.MomChangePct,
		})
	}

	budgets := limitSlice(snapshot.Budgets, budgetLimit)
	modelBudgets := make([]modelBudget, 0, len(budgets))
	for _, item := range budgets {
		modelBudgets = append(modelBudgets, modelBudget{
			Category: item.Category,
			LimitRub: toRubles(item.LimitMinor),
			SpentRub: toRubles(item.SpentMinor),
			Pct:      item.Pct,
			IsOver:   item.IsOver,
		})
	}

	goals := limitSlice(snapshot.Goals, goalLimit)
	modelGoals := make([]modelGoal, 0, len(goals))
	for _, item := range goals {
		modelGoals = append(modelGoals, modelGoal{
			Name:         item.Name,
			TargetRub:    toRubles(item.TargetMinor),
			SavedRub:     toRubles(item.SavedMinor),
			RemainingRub: toRubles(item.RemainingMinor),
			TargetOn:     item.TargetOn,
			Priority:     item.Priority,
			Status:       item.Status,
		})
	}

	anomalies := limitSlice(snapshot.Anomalies, anomalyLimit)
	modelAnomalies := make([]modelAnomaly, 0, len(anomalies))
	for _, item := range anomalies {
		modelAnomalies = append(modelAnomalies, modelAnomaly{
			Category:       item.Category,
			AmountRub:      toRubles(item.AmountMinor),
			AvgCategoryRub: toRubles(item.AvgCategoryMinor),
			Ratio:          item.Ratio,
			OccurredOn:     item.OccurredOn,
		})
	}

	var topExpense *modelTopExpense
	if snapshot.TopExpense != nil {
		topExpense = &modelTopExpense{
			AmountRub:  toRubles(snapshot.TopExpense.AmountMinor),
			Category:   snapshot.TopExpense.Category,
			OccurredOn: snapshot.TopExpense.OccurredOn,
		}
	}

	return modelSnapshot{
		Period: snapshot.Period,
		Summary: modelSummary{
			IncomeRub:          toRubles(snapshot.Summary.IncomeMinor),
			ExpenseRub:         toRubles(snapshot.Summary.ExpenseMinor),
			NetRub:             toRubles(snapshot.Summary.NetMinor),
			SavingsRatePct:     snapshot.Summary.SavingsRatePct,
			AvgDailyExpenseRub: toRubles(snapshot.Summary.AvgDailyExpenseMinor),
		},
		Insights:   buildInsights(snapshot, insightLimit),
		Categories: modelCategories,
		SpendingTypes: modelSpendingTypes{
			NecessaryRub: toRubles(snapshot.SpendingTypes.NecessaryMinor),
			WantsRub:     toRubles(snapshot.SpendingTypes.WantsMinor),
			ImpulsiveRub: toRubles(snapshot.SpendingTypes.ImpulsiveMinor),
			RegularRub:   toRubles(snapshot.SpendingTypes.RegularMinor),
			NecessaryPct: snapshot.SpendingTypes.NecessaryPct,
			WantsPct:     snapshot.SpendingTypes.WantsPct,
			ImpulsivePct: snapshot.SpendingTypes.ImpulsivePct,
			RegularPct:   snapshot.SpendingTypes.RegularPct,
		},
		Budgets: modelBudgets,
		Recurring: modelRecurring{
			MonthlyTotalRub: toRubles(snapshot.Recurring.MonthlyTotalMinor),
			ItemsCount:      snapshot.Recurring.ItemsCount,
		},
		Goals: modelGoals,
		Debts: modelDebts{
			IOweRub:     toRubles(snapshot.Debts.IOweMinor),
			OwedToMeRub: toRubles(snapshot.Debts.OwedToMeMinor),
			ActiveCount: snapshot.Debts.ActiveCount,
		},
		NetWorth: modelNetWorth{
			TotalRub:    toRubles(snapshot.NetWorth.TotalMinor),
			FreeRub:     toRubles(snapshot.NetWorth.FreeMinor),
			ReservedRub: toRubles(snapshot.NetWorth.ReservedMinor),
		},
		Forecast: modelForecast{
			EndOfMonthRub: toRubles(snapshot.Forecast.EndOfMonthMinor),
			AvgDailyRub:   toRubles(snapshot.Forecast.AvgDailyMinor),
			DaysLeft:      snapshot.Forecast.DaysLeft,
		},
		Anomalies:  modelAnomalies,
		TopExpense: topExpense,
	}
}

func buildInsights(snapshot Snapshot, limit int) []string {
	if limit <= 0 {
		return []string{}
	}
	insights := make([]string, 0, limit)
	add := func(format string, args ...any) {
		if len(insights) < limit {
			insights = append(insights, fmt.Sprintf(format, args...))
		}
	}

	if len(snapshot.Categories) > 0 && snapshot.Summary.ExpenseMinor > 0 {
		top := snapshot.Categories[0]
		add("Больше всего вы тратите на %s (%.0f%% расходов).", top.Category, top.SharePct)
	}

	add("Свободно %s, резерв целей %s.",
		formatInsightMoney(snapshot.NetWorth.FreeMinor),
		formatInsightMoney(snapshot.NetWorth.ReservedMinor))

	for _, category := range snapshot.Categories {
		if category.MomChangePct > 15 {
			add("Расходы на %s выросли на %.0f%% к прошлому месяцу.",
				category.Category, category.MomChangePct)
		}
	}

	for _, budget := range snapshot.Budgets {
		if budget.Pct > 80 {
			add("Бюджет %s использован на %.0f%% (%s из %s).",
				budget.Category, budget.Pct,
				formatInsightMoney(budget.SpentMinor),
				formatInsightMoney(budget.LimitMinor))
		}
	}

	for _, anomaly := range snapshot.Anomalies {
		if anomaly.Ratio > 2 {
			add("Необычно крупная трата: %s, %s.",
				formatInsightMoney(anomaly.AmountMinor), anomaly.Category)
		}
	}

	if snapshot.TopExpense != nil {
		add("Самая крупная операция — %s, %s, %s.",
			formatInsightMoney(snapshot.TopExpense.AmountMinor),
			snapshot.TopExpense.Category,
			formatInsightDate(snapshot.TopExpense.OccurredOn))
	}

	if snapshot.Recurring.MonthlyTotalMinor > 0 {
		add("Регулярные расходы: %s/мес (%d платежей).",
			formatInsightMoney(snapshot.Recurring.MonthlyTotalMinor),
			snapshot.Recurring.ItemsCount)
	}

	return insights
}

func formatInsightMoney(minor int64) string {
	sign := ""
	if minor < 0 {
		sign = "-"
		minor = -minor
	}
	rublesValue := minor / 100
	kopecks := minor % 100
	if kopecks == 0 {
		return fmt.Sprintf("%s%d ₽", sign, rublesValue)
	}
	return fmt.Sprintf("%s%d,%02d ₽", sign, rublesValue, kopecks)
}

func formatInsightDate(value string) string {
	parsed, err := time.Parse("2006-01-02", value)
	if err != nil {
		return value
	}
	months := [...]string{
		"января", "февраля", "марта", "апреля", "мая", "июня",
		"июля", "августа", "сентября", "октября", "ноября", "декабря",
	}
	return fmt.Sprintf("%d %s", parsed.Day(), months[parsed.Month()-1])
}

func limitSlice[T any](items []T, limit int) []T {
	if limit < 0 {
		limit = 0
	}
	if len(items) > limit {
		items = items[:limit]
	}
	if items == nil {
		return nil
	}
	return append([]T(nil), items...)
}
