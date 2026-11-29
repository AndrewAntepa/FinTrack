package ai

import (
	"context"
	"errors"
	"fmt"
	"math"
	"os"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
)

const (
	defaultDBTimeout = 5 * time.Second

	periodThisMonth    = "this_month"
	periodLastMonth    = "last_month"
	periodLast3Months  = "last_3_months"
	periodLast6Months  = "last_6_months"
	periodYear         = "year"
	periodCustom       = "custom"
	maxPeriodMonths    = 24
	maxCategories      = 5
	maxAnomalies       = 5
	maxGoalsForModel   = 5
	maxBudgetsForModel = 5
)

// ErrInvalidPeriod is returned for an unknown period type or invalid custom range.
var ErrInvalidPeriod = errors.New("invalid period")

// Queryer is implemented by *pgxpool.Pool and test doubles.
type Queryer interface {
	Query(ctx context.Context, sql string, args ...any) (pgx.Rows, error)
	QueryRow(ctx context.Context, sql string, args ...any) pgx.Row
}

// PeriodInput identifies the requested reporting window.
type PeriodInput struct {
	Type string
	From string
	To   string
}

// Period is the resolved, inclusive reporting window.
type Period struct {
	Type string `json:"type"`
	From string `json:"from"`
	To   string `json:"to"`
	Days int    `json:"days"`
}

type periodBounds struct {
	Period
	from time.Time
	to   time.Time
}

// Snapshot is the deterministic financial context for the model.
type Snapshot struct {
	Period        Period              `json:"period"`
	Summary       Summary             `json:"summary"`
	Categories    []CategorySnapshot  `json:"categories"`
	SpendingTypes SpendingTypes       `json:"spending_types"`
	Budgets       []BudgetSnapshot    `json:"budgets"`
	Recurring     RecurringSnapshot   `json:"recurring"`
	Goals         []GoalSnapshot      `json:"goals"`
	Debts         DebtsSnapshot       `json:"debts"`
	NetWorth      NetWorthSnapshot    `json:"net_worth"`
	Forecast      ForecastSnapshot    `json:"forecast"`
	Anomalies     []AnomalySnapshot   `json:"anomalies"`
	TopExpense    *TopExpenseSnapshot `json:"top_expense,omitempty"`
}

type Summary struct {
	IncomeMinor          int64   `json:"income_minor"`
	ExpenseMinor         int64   `json:"expense_minor"`
	NetMinor             int64   `json:"net_minor"`
	SavingsRatePct       float64 `json:"savings_rate_pct"`
	AvgDailyExpenseMinor int64   `json:"avg_daily_expense_minor"`
}

type CategorySnapshot struct {
	Category     string  `json:"category"`
	ExpenseMinor int64   `json:"expense_minor"`
	SharePct     float64 `json:"share_pct"`
	TxCount      int64   `json:"tx_count"`
	MomChangePct float64 `json:"mom_change_pct"`
}

type SpendingTypes struct {
	NecessaryMinor int64   `json:"necessary_minor"`
	WantsMinor     int64   `json:"wants_minor"`
	ImpulsiveMinor int64   `json:"impulsive_minor"`
	RegularMinor   int64   `json:"regular_minor"`
	NecessaryPct   float64 `json:"necessary_pct"`
	WantsPct       float64 `json:"wants_pct"`
	ImpulsivePct   float64 `json:"impulsive_pct"`
	RegularPct     float64 `json:"regular_pct"`
}

type BudgetSnapshot struct {
	Category   string  `json:"category"`
	LimitMinor int64   `json:"limit_minor"`
	SpentMinor int64   `json:"spent_minor"`
	Pct        float64 `json:"pct"`
	IsOver     bool    `json:"is_over"`
}

type RecurringSnapshot struct {
	MonthlyTotalMinor int64 `json:"monthly_total_minor"`
	ItemsCount        int   `json:"items_count"`
}

type GoalSnapshot struct {
	Name           string  `json:"name"`
	TargetMinor    int64   `json:"target_minor"`
	SavedMinor     int64   `json:"saved_minor"`
	RemainingMinor int64   `json:"remaining_minor"`
	TargetOn       *string `json:"target_on,omitempty"`
	Priority       string  `json:"priority"`
	Status         string  `json:"status"`
}

type DebtsSnapshot struct {
	IOweMinor     int64 `json:"i_owe_minor"`
	OwedToMeMinor int64 `json:"owed_to_me_minor"`
	ActiveCount   int   `json:"active_count"`
}

type NetWorthSnapshot struct {
	TotalMinor    int64 `json:"total_minor"`
	FreeMinor     int64 `json:"free_minor"`
	ReservedMinor int64 `json:"reserved_minor"`
}

type ForecastSnapshot struct {
	EndOfMonthMinor int64 `json:"end_of_month_minor"`
	AvgDailyMinor   int64 `json:"avg_daily_minor"`
	DaysLeft        int   `json:"days_left"`
}

type AnomalySnapshot struct {
	Category         string  `json:"category"`
	AmountMinor      int64   `json:"amount_minor"`
	AvgCategoryMinor int64   `json:"avg_category_minor"`
	Ratio            float64 `json:"ratio"`
	OccurredOn       string  `json:"occurred_on"`
}

type TopExpenseSnapshot struct {
	AmountMinor int64   `json:"amount_minor"`
	Category    string  `json:"category"`
	OccurredOn  string  `json:"occurred_on"`
	Note        *string `json:"note,omitempty"`
}

// Metrics builds snapshots with a configurable DB timeout.
type Metrics struct {
	database Queryer
	timeout  time.Duration
}

func NewMetrics(database Queryer, timeout time.Duration) *Metrics {
	if timeout <= 0 {
		timeout = defaultDBTimeout
	}
	return &Metrics{database: database, timeout: timeout}
}

// BuildSnapshot implements the httpapi snapshot service.
func (m *Metrics) BuildSnapshot(ctx context.Context, userID string, input PeriodInput) (Snapshot, error) {
	if m == nil {
		return Snapshot{}, errors.New("metrics service is nil")
	}
	return BuildSnapshotWithTimeout(ctx, m.database, userID, input, m.timeout)
}

// BuildSnapshot is the default entry point with a 5 second database timeout.
func BuildSnapshot(ctx context.Context, database Queryer, userID string, input PeriodInput) (Snapshot, error) {
	return BuildSnapshotWithTimeout(ctx, database, userID, input, defaultDBTimeout)
}

// BuildSnapshotWithTimeout builds a snapshot using the supplied DB timeout.
func BuildSnapshotWithTimeout(ctx context.Context, database Queryer, userID string, input PeriodInput, timeout time.Duration) (Snapshot, error) {
	if database == nil {
		return Snapshot{}, errors.New("database is required")
	}
	if strings.TrimSpace(userID) == "" {
		return Snapshot{}, errors.New("user id is required")
	}
	if timeout <= 0 {
		timeout = defaultDBTimeout
	}

	now := snapshotNow()
	period, err := resolvePeriod(input, now)
	if err != nil {
		return Snapshot{}, err
	}

	ctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()

	var snapshot Snapshot
	snapshot.Period = period.Period

	summary, err := fetchSummary(ctx, database, userID, period.from, period.to)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query summary: %w", err)
	}
	snapshot.Summary = buildSummary(summary.IncomeMinor, summary.ExpenseMinor, period.Days)

	currentCategories, err := fetchCategories(ctx, database, userID, period.from, period.to, maxCategories)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query categories: %w", err)
	}
	previousPeriod := previousBounds(period)
	previousCategories, err := fetchCategoryTotals(ctx, database, userID, previousPeriod.from, previousPeriod.to)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query previous categories: %w", err)
	}
	snapshot.Categories = buildCategories(currentCategories, previousCategories, summary.ExpenseMinor, maxCategories)

	spending, err := fetchSpendingTypes(ctx, database, userID, period.from, period.to)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query spending types: %w", err)
	}
	snapshot.SpendingTypes = buildSpendingTypes(spending, summary.ExpenseMinor)

	budgets, err := fetchBudgets(ctx, database, userID, period.to)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query budgets: %w", err)
	}
	snapshot.Budgets = buildBudgets(budgets)

	recurring, err := fetchRecurring(ctx, database, userID)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query recurring: %w", err)
	}
	snapshot.Recurring.MonthlyTotalMinor, snapshot.Recurring.ItemsCount = normalizeRecurring(recurring)

	goals, err := fetchGoals(ctx, database, userID)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query goals: %w", err)
	}
	snapshot.Goals = goals

	debts, err := fetchDebts(ctx, database, userID)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query debts: %w", err)
	}
	snapshot.Debts = debts

	accounts, err := fetchAccountTotals(ctx, database, userID)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query accounts: %w", err)
	}
	reserved, err := fetchReservedGoals(ctx, database, userID)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query reserved goals: %w", err)
	}
	snapshot.NetWorth = buildNetWorth(accounts.ordinaryPositive, accounts.creditPositive, reserved)

	currentMonth, err := currentMonthBounds(now)
	if err != nil {
		return Snapshot{}, err
	}
	monthSummary, err := fetchSummary(ctx, database, userID, currentMonth.from, currentMonth.to)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query current month summary: %w", err)
	}
	upcomingRecurring, err := fetchUpcomingRecurring(ctx, database, userID, currentMonth.to, endOfMonth(currentMonth.to))
	if err != nil {
		return Snapshot{}, fmt.Errorf("query upcoming recurring: %w", err)
	}
	daysElapsed := currentMonth.to.Day()
	daysLeft := daysInMonth(currentMonth.to) - daysElapsed
	snapshot.Forecast = buildForecast(snapshot.NetWorth.FreeMinor, monthSummary.ExpenseMinor,
		daysElapsed, daysLeft, upcomingRecurring)

	anomalies, err := fetchAnomalies(ctx, database, userID, period.from, period.to)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query anomalies: %w", err)
	}
	snapshot.Anomalies = buildAnomalies(anomalies, maxAnomalies)

	topExpense, err := fetchTopExpense(ctx, database, userID, period.from, period.to)
	if err != nil {
		return Snapshot{}, fmt.Errorf("query top expense: %w", err)
	}
	snapshot.TopExpense = topExpense

	return snapshot, nil
}

// ---------------------------------------------------------------- periods

func resolvePeriod(input PeriodInput, now time.Time) (periodBounds, error) {
	periodType := strings.ToLower(strings.TrimSpace(input.Type))
	if periodType == "" {
		periodType = periodThisMonth
	}

	today := dateOnly(now)
	var from, to time.Time

	switch periodType {
	case periodThisMonth:
		from = startOfMonth(today)
		to = today
	case periodLastMonth:
		from = startOfMonth(today).AddDate(0, -1, 0)
		to = startOfMonth(today).AddDate(0, 0, -1)
	case periodLast3Months:
		from = startOfMonth(today).AddDate(0, -2, 0)
		to = today
	case periodLast6Months:
		from = startOfMonth(today).AddDate(0, -5, 0)
		to = today
	case periodYear:
		from = time.Date(today.Year(), time.January, 1, 0, 0, 0, 0, today.Location())
		to = today
	case periodCustom:
		var err error
		from, err = parseDate(input.From, now.Location())
		if err != nil {
			return periodBounds{}, fmt.Errorf("%w: from must be yyyy-mm-dd", ErrInvalidPeriod)
		}
		to, err = parseDate(input.To, now.Location())
		if err != nil {
			return periodBounds{}, fmt.Errorf("%w: to must be yyyy-mm-dd", ErrInvalidPeriod)
		}
	default:
		return periodBounds{}, fmt.Errorf("%w: unknown period %q", ErrInvalidPeriod, periodType)
	}

	if from.After(to) {
		return periodBounds{}, fmt.Errorf("%w: from is after to", ErrInvalidPeriod)
	}
	if to.After(from.AddDate(0, maxPeriodMonths, 0)) {
		return periodBounds{}, fmt.Errorf("%w: period exceeds %d months", ErrInvalidPeriod, maxPeriodMonths)
	}

	days := int(to.Sub(from).Hours()/24) + 1
	if days < 1 {
		days = 1
	}

	return periodBounds{
		Period: Period{
			Type: periodType,
			From: from.Format("2006-01-02"),
			To:   to.Format("2006-01-02"),
			Days: days,
		},
		from: from,
		to:   to,
	}, nil
}

func previousBounds(period periodBounds) periodBounds {
	previousTo := period.from.AddDate(0, 0, -1)
	previousFrom := previousTo.AddDate(0, 0, -(period.Days - 1))
	return periodBounds{
		from: previousFrom,
		to:   previousTo,
	}
}

func currentMonthBounds(now time.Time) (periodBounds, error) {
	today := dateOnly(now)
	return periodBounds{
		Period: Period{
			Type: periodThisMonth,
			From: startOfMonth(today).Format("2006-01-02"),
			To:   today.Format("2006-01-02"),
		},
		from: startOfMonth(today),
		to:   today,
	}, nil
}

func parseDate(value string, location *time.Location) (time.Time, error) {
	trimmed := strings.TrimSpace(value)
	if trimmed == "" {
		return time.Time{}, errors.New("empty date")
	}
	return time.ParseInLocation("2006-01-02", trimmed, location)
}

// snapshotNow returns the server-local calendar time. The API image is built
// FROM scratch, so time.Local is UTC inside the container even though the host
// and clients use UTC+8. In that case use a fixed UTC+8 zone so "today" matches
// the occurred_on dates produced by clients. An explicit TZ (e.g. TZ=UTC) is
// respected.
func snapshotNow() time.Time {
	local := time.Local
	return snapshotTime(time.Now(), local, isImplicitServerUTC(local))
}

func snapshotTime(now time.Time, local *time.Location, implicitUTC bool) time.Time {
	if local == nil {
		local = time.Local
	}
	candidate := now.In(local)
	if _, offset := candidate.Zone(); offset == 0 && implicitUTC {
		return candidate.In(time.FixedZone("UTC+8", 8*60*60))
	}
	return candidate
}

// isImplicitServerUTC reports a UTC Local that was not requested via TZ. This
// is the case in the scratch API image, which has no tzdata or /etc/localtime.
func isImplicitServerUTC(local *time.Location) bool {
	if strings.TrimSpace(os.Getenv("TZ")) != "" {
		return false
	}
	return local != nil && local.String() == "UTC"
}

func dateOnly(value time.Time) time.Time {
	return time.Date(value.Year(), value.Month(), value.Day(), 0, 0, 0, 0, value.Location())
}

func startOfMonth(value time.Time) time.Time {
	return time.Date(value.Year(), value.Month(), 1, 0, 0, 0, 0, value.Location())
}

func endOfMonth(value time.Time) time.Time {
	return startOfMonth(value).AddDate(0, 1, -1)
}

func daysInMonth(value time.Time) int {
	return endOfMonth(value).Day()
}

// --------------------------------------------------------------- summary

type summaryTotals struct {
	IncomeMinor  int64
	ExpenseMinor int64
}

func buildSummary(incomeMinor, expenseMinor int64, days int) Summary {
	if days < 1 {
		days = 1
	}
	net := incomeMinor - expenseMinor
	savingsRate := 0.0
	if incomeMinor > 0 && net > 0 {
		savingsRate = round1(float64(net) / float64(incomeMinor) * 100)
	}
	return Summary{
		IncomeMinor:          incomeMinor,
		ExpenseMinor:         expenseMinor,
		NetMinor:             net,
		SavingsRatePct:       savingsRate,
		AvgDailyExpenseMinor: int64(math.Round(float64(expenseMinor) / float64(days))),
	}
}

// ------------------------------------------------------------- categories

type categoryTotal struct {
	Category     string
	ExpenseMinor int64
	TxCount      int64
}

func buildCategories(current []categoryTotal, previous map[string]int64, totalExpense int64, limit int) []CategorySnapshot {
	if limit <= 0 || limit > maxCategories {
		limit = maxCategories
	}
	if len(current) > limit {
		current = current[:limit]
	}

	result := make([]CategorySnapshot, 0, len(current))
	for _, item := range current {
		momChange := 0.0
		if previousAmount := previous[item.Category]; previousAmount > 0 {
			momChange = round1(float64(item.ExpenseMinor-previousAmount) / float64(previousAmount) * 100)
		}
		result = append(result, CategorySnapshot{
			Category:     item.Category,
			ExpenseMinor: item.ExpenseMinor,
			SharePct:     sharePercent(item.ExpenseMinor, totalExpense),
			TxCount:      item.TxCount,
			MomChangePct: momChange,
		})
	}
	return result
}

// --------------------------------------------------------- spending types

func buildSpendingTypes(totals map[string]int64, totalExpense int64) SpendingTypes {
	types := SpendingTypes{
		NecessaryMinor: totals["necessary"],
		WantsMinor:     totals["wants"],
		ImpulsiveMinor: totals["impulsive"],
		RegularMinor:   totals["regular"],
	}
	types.NecessaryPct = sharePercent(types.NecessaryMinor, totalExpense)
	types.WantsPct = sharePercent(types.WantsMinor, totalExpense)
	types.ImpulsivePct = sharePercent(types.ImpulsiveMinor, totalExpense)
	types.RegularPct = sharePercent(types.RegularMinor, totalExpense)
	return types
}

// --------------------------------------------------------------- budgets

type budgetRow struct {
	Category   string
	LimitMinor int64
	SpentMinor int64
}

func buildBudgets(rows []budgetRow) []BudgetSnapshot {
	result := make([]BudgetSnapshot, 0, len(rows))
	for _, row := range rows {
		pct := 0.0
		if row.LimitMinor > 0 {
			pct = round1(float64(row.SpentMinor) / float64(row.LimitMinor) * 100)
		}
		result = append(result, BudgetSnapshot{
			Category:   row.Category,
			LimitMinor: row.LimitMinor,
			SpentMinor: row.SpentMinor,
			Pct:        pct,
			IsOver:     row.SpentMinor >= row.LimitMinor,
		})
	}
	return result
}

// ------------------------------------------------------------- recurring

type recurringRow struct {
	AmountMinor int64
	Frequency   string
}

func normalizeRecurring(rows []recurringRow) (int64, int) {
	total := 0.0
	for _, row := range rows {
		switch strings.ToLower(strings.TrimSpace(row.Frequency)) {
		case "weekly":
			total += float64(row.AmountMinor) * 4.33
		case "daily":
			total += float64(row.AmountMinor) * 30
		case "yearly":
			total += float64(row.AmountMinor) / 12
		default: // monthly
			total += float64(row.AmountMinor)
		}
	}
	return int64(math.Round(total)), len(rows)
}

// ------------------------------------------------------------- net worth

type accountTotals struct {
	ordinaryPositive int64
	creditPositive   int64
}

func buildNetWorth(ordinaryPositive, creditPositive, reserved int64) NetWorthSnapshot {
	if ordinaryPositive < 0 {
		ordinaryPositive = 0
	}
	if creditPositive < 0 {
		creditPositive = 0
	}
	if reserved < 0 {
		reserved = 0
	}

	free := ordinaryPositive - reserved
	if free < 0 {
		free = 0
	}

	return NetWorthSnapshot{
		TotalMinor:    ordinaryPositive - creditPositive,
		FreeMinor:     free,
		ReservedMinor: reserved,
	}
}

// -------------------------------------------------------------- forecast

func buildForecast(freeMinor, monthExpenseMinor int64, daysElapsed, daysLeft int, upcomingRecurringMinor int64) ForecastSnapshot {
	if daysElapsed < 1 {
		daysElapsed = 1
	}
	if daysLeft < 0 {
		daysLeft = 0
	}
	avgDaily := int64(math.Round(float64(monthExpenseMinor) / float64(daysElapsed)))
	end := freeMinor - avgDaily*int64(daysLeft) - upcomingRecurringMinor
	return ForecastSnapshot{
		EndOfMonthMinor: end,
		AvgDailyMinor:   avgDaily,
		DaysLeft:        daysLeft,
	}
}

// ------------------------------------------------------------- anomalies

type anomalyCandidate struct {
	Category    string
	AmountMinor int64
	AvgMinor    float64
	OccurredOn  time.Time
}

func buildAnomalies(candidates []anomalyCandidate, limit int) []AnomalySnapshot {
	if limit <= 0 || limit > maxAnomalies {
		limit = maxAnomalies
	}
	if len(candidates) > limit {
		candidates = candidates[:limit]
	}

	result := make([]AnomalySnapshot, 0, len(candidates))
	for _, candidate := range candidates {
		if candidate.AvgMinor <= 0 {
			continue
		}
		result = append(result, AnomalySnapshot{
			Category:         candidate.Category,
			AmountMinor:      candidate.AmountMinor,
			AvgCategoryMinor: int64(math.Round(candidate.AvgMinor)),
			Ratio:            round1(float64(candidate.AmountMinor) / candidate.AvgMinor),
			OccurredOn:       candidate.OccurredOn.Format("2006-01-02"),
		})
	}
	return result
}

// ----------------------------------------------------------------- utils

func sharePercent(part, total int64) float64 {
	if total <= 0 {
		return 0
	}
	return round1(float64(part) / float64(total) * 100)
}

func round1(value float64) float64 {
	return math.Round(value*10) / 10
}
