package ai

import (
	"context"
	"errors"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
)

// expenseCondition mirrors Android SQL_EXPENSE_CONDITION:
// ordinary-account expenses, credit-card repayments, and transfers whose
// target is a credit card. Credit-card purchases, goal_* and debt_repayment
// are excluded.
const expenseCondition = `(
	(tx.type = 'expense' AND (a.id IS NULL OR a.type <> 'credit_card'))
	OR tx.type = 'credit_payment'
	OR (tx.type = 'transfer' AND tgt.type = 'credit_card')
)`

const txFrom = `
	FROM tx
	LEFT JOIN accounts a ON a.id = tx.account_id
	LEFT JOIN accounts tgt ON tgt.id = tx.target_account_id
	WHERE tx.user_id = $1::uuid
	  AND tx.deleted_at IS NULL
`

func fetchSummary(ctx context.Context, database Queryer, userID string, from, to time.Time) (summaryTotals, error) {
	var totals summaryTotals
	err := database.QueryRow(ctx, `
		SELECT
			COALESCE(SUM(CASE WHEN tx.type = 'income' THEN tx.amount_minor ELSE 0 END), 0),
			COALESCE(SUM(CASE WHEN `+expenseCondition+` THEN tx.amount_minor ELSE 0 END), 0)
	`+txFrom+`
		  AND tx.occurred_on BETWEEN $2::date AND $3::date
	`, userID, formatDate(from), formatDate(to)).Scan(&totals.IncomeMinor, &totals.ExpenseMinor)
	if err != nil {
		return summaryTotals{}, err
	}
	return totals, nil
}

func fetchCategories(ctx context.Context, database Queryer, userID string, from, to time.Time, limit int) ([]categoryTotal, error) {
	rows, err := database.Query(ctx, `
		SELECT tx.category, COALESCE(SUM(tx.amount_minor), 0), COUNT(*)
	`+txFrom+`
		  AND tx.occurred_on BETWEEN $2::date AND $3::date
		  AND `+expenseCondition+`
		GROUP BY tx.category
		ORDER BY 2 DESC
		LIMIT $4
	`, userID, formatDate(from), formatDate(to), limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var result []categoryTotal
	for rows.Next() {
		var item categoryTotal
		if err := rows.Scan(&item.Category, &item.ExpenseMinor, &item.TxCount); err != nil {
			return nil, err
		}
		result = append(result, item)
	}
	return result, rows.Err()
}

func fetchCategoryTotals(ctx context.Context, database Queryer, userID string, from, to time.Time) (map[string]int64, error) {
	rows, err := database.Query(ctx, `
		SELECT tx.category, COALESCE(SUM(tx.amount_minor), 0)
	`+txFrom+`
		  AND tx.occurred_on BETWEEN $2::date AND $3::date
		  AND `+expenseCondition+`
		GROUP BY tx.category
	`, userID, formatDate(from), formatDate(to))
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	result := make(map[string]int64)
	for rows.Next() {
		var category string
		var amount int64
		if err := rows.Scan(&category, &amount); err != nil {
			return nil, err
		}
		result[category] = amount
	}
	return result, rows.Err()
}

func fetchSpendingTypes(ctx context.Context, database Queryer, userID string, from, to time.Time) (map[string]int64, error) {
	rows, err := database.Query(ctx, `
		SELECT COALESCE(tx.spending_type, 'necessary'), COALESCE(SUM(tx.amount_minor), 0)
	`+txFrom+`
		  AND tx.occurred_on BETWEEN $2::date AND $3::date
		  AND `+expenseCondition+`
		GROUP BY 1
	`, userID, formatDate(from), formatDate(to))
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	result := make(map[string]int64)
	for rows.Next() {
		var spendingType string
		var amount int64
		if err := rows.Scan(&spendingType, &amount); err != nil {
			return nil, err
		}
		result[spendingType] += amount
	}
	return result, rows.Err()
}

func fetchBudgets(ctx context.Context, database Queryer, userID string, periodTo time.Time) ([]budgetRow, error) {
	monthFrom := startOfMonth(periodTo)
	monthTo := endOfMonth(periodTo)

	rows, err := database.Query(ctx, `
		SELECT b.category, b.limit_minor,
			COALESCE(SUM(CASE WHEN `+expenseCondition+` THEN tx.amount_minor ELSE 0 END), 0) AS spent
		FROM budgets b
		LEFT JOIN tx ON tx.user_id = b.user_id
			AND tx.deleted_at IS NULL
			AND tx.occurred_on BETWEEN $2::date AND $3::date
			AND tx.category = b.category
			AND (b.account_id IS NULL OR tx.account_id = b.account_id)
		LEFT JOIN accounts a ON a.id = tx.account_id
		LEFT JOIN accounts tgt ON tgt.id = tx.target_account_id
		WHERE b.user_id = $1::uuid
		  AND b.deleted_at IS NULL
		  AND b.is_active = true
		GROUP BY b.id, b.category, b.limit_minor
		ORDER BY b.category, b.id
	`, userID, formatDate(monthFrom), formatDate(monthTo))
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var result []budgetRow
	for rows.Next() {
		var item budgetRow
		if err := rows.Scan(&item.Category, &item.LimitMinor, &item.SpentMinor); err != nil {
			return nil, err
		}
		result = append(result, item)
	}
	return result, rows.Err()
}

func fetchRecurring(ctx context.Context, database Queryer, userID string) ([]recurringRow, error) {
	rows, err := database.Query(ctx, `
		SELECT amount_minor, frequency
		FROM recurring_tx
		WHERE user_id = $1::uuid
		  AND deleted_at IS NULL
		  AND is_active = true
		  AND type = 'expense'
	`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var result []recurringRow
	for rows.Next() {
		var item recurringRow
		if err := rows.Scan(&item.AmountMinor, &item.Frequency); err != nil {
			return nil, err
		}
		result = append(result, item)
	}
	return result, rows.Err()
}

func fetchGoals(ctx context.Context, database Queryer, userID string) ([]GoalSnapshot, error) {
	rows, err := database.Query(ctx, `
		SELECT name, target_amount_minor, saved_amount_minor, target_on, priority, status
		FROM goals
		WHERE user_id = $1::uuid
		  AND deleted_at IS NULL
		ORDER BY CASE priority WHEN 'high' THEN 0 WHEN 'medium' THEN 1 ELSE 2 END, created_at ASC
		LIMIT 20
	`, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var result []GoalSnapshot
	for rows.Next() {
		var (
			item     GoalSnapshot
			targetOn pgtype.Date
		)
		if err := rows.Scan(&item.Name, &item.TargetMinor, &item.SavedMinor,
			&targetOn, &item.Priority, &item.Status); err != nil {
			return nil, err
		}
		if targetOn.Valid {
			value := targetOn.Time.Format("2006-01-02")
			item.TargetOn = &value
		}
		item.RemainingMinor = item.TargetMinor - item.SavedMinor
		if item.RemainingMinor < 0 {
			item.RemainingMinor = 0
		}
		result = append(result, item)
	}
	return result, rows.Err()
}

func fetchDebts(ctx context.Context, database Queryer, userID string) (DebtsSnapshot, error) {
	rows, err := database.Query(ctx, `
		SELECT direction, COALESCE(SUM(remaining_amount_minor), 0), COUNT(*)
		FROM debts
		WHERE user_id = $1::uuid
		  AND deleted_at IS NULL
		  AND remaining_amount_minor > 0
		GROUP BY direction
	`, userID)
	if err != nil {
		return DebtsSnapshot{}, err
	}
	defer rows.Close()

	var result DebtsSnapshot
	for rows.Next() {
		var (
			direction string
			amount    int64
			count     int
		)
		if err := rows.Scan(&direction, &amount, &count); err != nil {
			return DebtsSnapshot{}, err
		}
		switch direction {
		case "i_owe":
			result.IOweMinor = amount
		case "owed_to_me":
			result.OwedToMeMinor = amount
		}
		result.ActiveCount += count
	}
	return result, rows.Err()
}

func fetchAccountTotals(ctx context.Context, database Queryer, userID string) (accountTotals, error) {
	rows, err := database.Query(ctx, `
		SELECT type,
			COALESCE(SUM(CASE WHEN balance_minor > 0 THEN balance_minor ELSE 0 END), 0)
		FROM accounts
		WHERE user_id = $1::uuid
		  AND deleted_at IS NULL
		GROUP BY type
	`, userID)
	if err != nil {
		return accountTotals{}, err
	}
	defer rows.Close()

	var totals accountTotals
	for rows.Next() {
		var (
			accountType string
			balance     int64
		)
		if err := rows.Scan(&accountType, &balance); err != nil {
			return accountTotals{}, err
		}
		if accountType == "credit_card" {
			totals.creditPositive += balance
		} else {
			totals.ordinaryPositive += balance
		}
	}
	return totals, rows.Err()
}

func fetchReservedGoals(ctx context.Context, database Queryer, userID string) (int64, error) {
	var reserved int64
	err := database.QueryRow(ctx, `
		SELECT COALESCE(SUM(saved_amount_minor), 0)
		FROM goals
		WHERE user_id = $1::uuid
		  AND deleted_at IS NULL
		  AND include_in_total = false
		  AND status = 'active'
	`, userID).Scan(&reserved)
	if err != nil {
		return 0, err
	}
	return reserved, nil
}

func fetchUpcomingRecurring(ctx context.Context, database Queryer, userID string, from, to time.Time) (int64, error) {
	var total int64
	err := database.QueryRow(ctx, `
		SELECT COALESCE(SUM(amount_minor), 0)
		FROM recurring_tx
		WHERE user_id = $1::uuid
		  AND deleted_at IS NULL
		  AND is_active = true
		  AND type = 'expense'
		  AND next_run_on > $2::date
		  AND next_run_on <= $3::date
	`, userID, formatDate(from), formatDate(to)).Scan(&total)
	if err != nil {
		return 0, err
	}
	return total, nil
}

func fetchAnomalies(ctx context.Context, database Queryer, userID string, from, to time.Time) ([]anomalyCandidate, error) {
	statsFrom := from.AddDate(0, -3, 0)
	rows, err := database.Query(ctx, `
		WITH stats AS (
			SELECT tx.category AS category, AVG(tx.amount_minor)::float8 AS avg_amount
			FROM tx
			LEFT JOIN accounts a ON a.id = tx.account_id
			LEFT JOIN accounts tgt ON tgt.id = tx.target_account_id
			WHERE tx.user_id = $1::uuid
			  AND tx.deleted_at IS NULL
			  AND tx.occurred_on >= $2::date
			  AND tx.occurred_on < $3::date
			  AND `+expenseCondition+`
			GROUP BY tx.category
		)
		SELECT tx.category, tx.amount_minor, tx.occurred_on, stats.avg_amount
		FROM tx
		LEFT JOIN accounts a ON a.id = tx.account_id
		LEFT JOIN accounts tgt ON tgt.id = tx.target_account_id
		JOIN stats ON stats.category = tx.category
		WHERE tx.user_id = $1::uuid
		  AND tx.deleted_at IS NULL
		  AND tx.occurred_on BETWEEN $3::date AND $4::date
		  AND `+expenseCondition+`
		  AND stats.avg_amount > 0
		  AND tx.amount_minor >= 2 * stats.avg_amount
		ORDER BY tx.amount_minor DESC
		LIMIT 5
	`, userID, formatDate(statsFrom), formatDate(from), formatDate(to))
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var result []anomalyCandidate
	for rows.Next() {
		var (
			item       anomalyCandidate
			occurredOn time.Time
		)
		if err := rows.Scan(&item.Category, &item.AmountMinor, &occurredOn, &item.AvgMinor); err != nil {
			return nil, err
		}
		item.OccurredOn = occurredOn
		result = append(result, item)
	}
	return result, rows.Err()
}

func fetchTopExpense(ctx context.Context, database Queryer, userID string, from, to time.Time) (*TopExpenseSnapshot, error) {
	var (
		item       TopExpenseSnapshot
		occurredOn time.Time
		note       pgtype.Text
	)
	err := database.QueryRow(ctx, `
		SELECT tx.amount_minor, tx.category, tx.occurred_on, tx.note
	`+txFrom+`
		  AND tx.occurred_on BETWEEN $2::date AND $3::date
		  AND `+expenseCondition+`
		ORDER BY tx.amount_minor DESC
		LIMIT 1
	`, userID, formatDate(from), formatDate(to)).Scan(
		&item.AmountMinor, &item.Category, &occurredOn, &note,
	)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	item.OccurredOn = occurredOn.Format("2006-01-02")
	if note.Valid {
		value := note.String
		item.Note = &value
	}
	return &item, nil
}

func formatDate(value time.Time) string {
	return value.Format("2006-01-02")
}
