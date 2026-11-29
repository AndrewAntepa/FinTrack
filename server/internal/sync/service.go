package sync

import (
	"context"
	"errors"
	"fmt"
	"sort"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"
)

const (
	// DefaultLimit is the default number of rows returned per pull.
	DefaultLimit = 500
	// MaxLimit is the maximum accepted limit per pull.
	MaxLimit = 2000

	zeroUUID = "00000000-0000-0000-0000-000000000000"
)

// ErrValidation is returned for malformed pull parameters.
var ErrValidation = errors.New("validation error")

var (
	epoch        = time.Date(1970, 1, 1, 0, 0, 0, 0, time.UTC)
	resyncWindow = 180 * 24 * time.Hour
)

// Service implements pull-based synchronization.
type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

// PullInput carries cursor and page size.
type PullInput struct {
	Since   time.Time
	SinceID string
	Limit   int
}

// Cursor is the (updated_at, id) position used by pull pagination.
type Cursor struct {
	UpdatedAt time.Time `json:"updated_at"`
	ID        string    `json:"id"`
}

// AccountChange is a synced account row.
type AccountChange struct {
	ID               string     `json:"id"`
	Name             string     `json:"name"`
	Type             string     `json:"type"`
	BalanceMinor     int64      `json:"balance_minor"`
	CreditLimitMinor *int64     `json:"credit_limit_minor"`
	Description      *string    `json:"description"`
	Color            *string    `json:"color"`
	SortOrder        int32      `json:"sort_order"`
	CreatedAt        time.Time  `json:"created_at"`
	UpdatedAt        time.Time  `json:"updated_at"`
	DeletedAt        *time.Time `json:"deleted_at,omitempty"`
	Revision         int64      `json:"revision"`
}

// TransactionChange is a synced tx row.
type TransactionChange struct {
	ID                    string     `json:"id"`
	Type                  string     `json:"type"`
	AmountMinor           int64      `json:"amount_minor"`
	AccountID             string     `json:"account_id"`
	TargetAccountID       *string    `json:"target_account_id"`
	Category              string     `json:"category"`
	Note                  *string    `json:"note"`
	OccurredOn            string     `json:"occurred_on"`
	SpendingType          *string    `json:"spending_type"`
	IsRecurring           bool       `json:"is_recurring"`
	RecurringID           *string    `json:"recurring_id"`
	OpGroupID             *string    `json:"op_group_id"`
	OperationID           string     `json:"operation_id"`
	ReversesTransactionID *string    `json:"reverses_transaction_id"`
	CreatedAt             time.Time  `json:"created_at"`
	UpdatedAt             time.Time  `json:"updated_at"`
	DeletedAt             *time.Time `json:"deleted_at,omitempty"`
	Revision              int64      `json:"revision"`
}

// DebtChange is a synced debt row.
type DebtChange struct {
	ID                   string     `json:"id"`
	Counterparty         string     `json:"counterparty"`
	Direction            string     `json:"direction"`
	OriginalAmountMinor  int64      `json:"original_amount_minor"`
	RemainingAmountMinor int64      `json:"remaining_amount_minor"`
	Description          *string    `json:"description"`
	DueOn                *string    `json:"due_on"`
	CreatedAt            time.Time  `json:"created_at"`
	UpdatedAt            time.Time  `json:"updated_at"`
	DeletedAt            *time.Time `json:"deleted_at,omitempty"`
	Revision             int64      `json:"revision"`
}

// DebtRepaymentChange is a synced debt_repayments row. The table has no
// updated_at/deleted_at/revision, so those fields are synthesized.
type DebtRepaymentChange struct {
	ID          string    `json:"id"`
	DebtID      string    `json:"debt_id"`
	AccountID   string    `json:"account_id"`
	AmountMinor int64     `json:"amount_minor"`
	OccurredOn  string    `json:"occurred_on"`
	Note        *string   `json:"note"`
	OperationID string    `json:"operation_id"`
	TxID        string    `json:"tx_id"`
	CreatedAt   time.Time `json:"created_at"`
	UpdatedAt   time.Time `json:"updated_at"`
	Revision    int64     `json:"revision"`
}

// GoalChange is a synced goal row.
type GoalChange struct {
	ID                string     `json:"id"`
	Name              string     `json:"name"`
	TargetAmountMinor int64      `json:"target_amount_minor"`
	SavedAmountMinor  int64      `json:"saved_amount_minor"`
	TargetOn          *string    `json:"target_on"`
	Description       *string    `json:"description"`
	Icon              *string    `json:"icon"`
	Priority          string     `json:"priority"`
	Status            string     `json:"status"`
	IncludeInTotal    bool       `json:"include_in_total"`
	CreatedAt         time.Time  `json:"created_at"`
	UpdatedAt         time.Time  `json:"updated_at"`
	DeletedAt         *time.Time `json:"deleted_at,omitempty"`
	Revision          int64      `json:"revision"`
}

// BudgetChange is a synced budget row.
type BudgetChange struct {
	ID                      string     `json:"id"`
	Category                string     `json:"category"`
	LimitMinor              int64      `json:"limit_minor"`
	AccountID               *string    `json:"account_id"`
	IsActive                bool       `json:"is_active"`
	WarningThresholdPercent int32      `json:"warning_threshold_percent"`
	CreatedAt               time.Time  `json:"created_at"`
	UpdatedAt               time.Time  `json:"updated_at"`
	DeletedAt               *time.Time `json:"deleted_at,omitempty"`
	Revision                int64      `json:"revision"`
}

// RecurringChange is a synced recurring_tx row.
type RecurringChange struct {
	ID           string     `json:"id"`
	Type         string     `json:"type"`
	AmountMinor  int64      `json:"amount_minor"`
	Category     string     `json:"category"`
	AccountID    string     `json:"account_id"`
	Frequency    string     `json:"frequency"`
	StartOn      string     `json:"start_on"`
	EndOn        *string    `json:"end_on"`
	NextRunOn    string     `json:"next_run_on"`
	LastRunOn    *string    `json:"last_run_on"`
	IsActive     bool       `json:"is_active"`
	Note         *string    `json:"note"`
	SpendingType *string    `json:"spending_type"`
	CreatedAt    time.Time  `json:"created_at"`
	UpdatedAt    time.Time  `json:"updated_at"`
	DeletedAt    *time.Time `json:"deleted_at,omitempty"`
	Revision     int64      `json:"revision"`
}

// FavoriteChange is a synced favorite_tx row.
type FavoriteChange struct {
	ID           string     `json:"id"`
	Name         string     `json:"name"`
	Type         string     `json:"type"`
	AmountMinor  int64      `json:"amount_minor"`
	Category     string     `json:"category"`
	AccountID    string     `json:"account_id"`
	Note         *string    `json:"note"`
	SpendingType *string    `json:"spending_type"`
	CreatedAt    time.Time  `json:"created_at"`
	UpdatedAt    time.Time  `json:"updated_at"`
	DeletedAt    *time.Time `json:"deleted_at,omitempty"`
	Revision     int64      `json:"revision"`
}

// CategoryChange is a synced categories row.
type CategoryChange struct {
	ID        string     `json:"id"`
	Name      string     `json:"name"`
	Type      string     `json:"type"`
	Icon      *string    `json:"icon"`
	Color     *string    `json:"color"`
	SortOrder int32      `json:"sort_order"`
	CreatedAt time.Time  `json:"created_at"`
	UpdatedAt time.Time  `json:"updated_at"`
	DeletedAt *time.Time `json:"deleted_at,omitempty"`
	Revision  int64      `json:"revision"`
}

// RuleChange is a synced user_classification_rules row.
type RuleChange struct {
	ID           string     `json:"id"`
	Pattern      string     `json:"pattern"`
	Category     string     `json:"category"`
	SpendingType string     `json:"spending_type"`
	CreatedAt    time.Time  `json:"created_at"`
	UpdatedAt    time.Time  `json:"updated_at"`
	DeletedAt    *time.Time `json:"deleted_at,omitempty"`
	Revision     int64      `json:"revision"`
}

// AdjustmentChange is a synced balance_adjustments row. The table has no
// updated_at/deleted_at/revision, so those fields are synthesized.
type AdjustmentChange struct {
	ID          string    `json:"id"`
	AccountID   string    `json:"account_id"`
	OperationID string    `json:"operation_id"`
	AmountMinor int64     `json:"amount_minor"`
	Reason      string    `json:"reason"`
	CreatedAt   time.Time `json:"created_at"`
	UpdatedAt   time.Time `json:"updated_at"`
	Revision    int64     `json:"revision"`
}

// Changes groups all synced entities.
type Changes struct {
	Accounts                []AccountChange       `json:"accounts"`
	Transactions            []TransactionChange   `json:"transactions"`
	Debts                   []DebtChange          `json:"debts"`
	DebtRepayments          []DebtRepaymentChange `json:"debt_repayments"`
	Goals                   []GoalChange          `json:"goals"`
	Budgets                 []BudgetChange        `json:"budgets"`
	RecurringTx             []RecurringChange     `json:"recurring_tx"`
	FavoriteTx              []FavoriteChange      `json:"favorite_tx"`
	Categories              []CategoryChange      `json:"categories"`
	UserClassificationRules []RuleChange          `json:"user_classification_rules"`
	BalanceAdjustments      []AdjustmentChange    `json:"balance_adjustments"`
}

// PullResult is the GET /sync/pull response body.
type PullResult struct {
	Changes            Changes   `json:"changes"`
	NextCursor         Cursor    `json:"next_cursor"`
	HasMore            bool      `json:"has_more"`
	RequiresFullResync bool      `json:"requires_full_resync"`
	ServerTime         time.Time `json:"server_time"`
}

type changeItem struct {
	updatedAt time.Time
	id        string
	payload   any
}

func emptyChanges() Changes {
	return Changes{
		Accounts:                make([]AccountChange, 0),
		Transactions:            make([]TransactionChange, 0),
		Debts:                   make([]DebtChange, 0),
		DebtRepayments:          make([]DebtRepaymentChange, 0),
		Goals:                   make([]GoalChange, 0),
		Budgets:                 make([]BudgetChange, 0),
		RecurringTx:             make([]RecurringChange, 0),
		FavoriteTx:              make([]FavoriteChange, 0),
		Categories:              make([]CategoryChange, 0),
		UserClassificationRules: make([]RuleChange, 0),
		BalanceAdjustments:      make([]AdjustmentChange, 0),
	}
}

// Pull returns changes newer than the supplied cursor for the current device.
func (s *Service) Pull(ctx context.Context, userID, deviceID string, input PullInput) (PullResult, error) {
	if !isUUID(userID) || !isUUID(deviceID) {
		return PullResult{}, fmt.Errorf("%w: invalid user or device id", ErrValidation)
	}

	since := input.Since
	if since.IsZero() {
		since = epoch
	}
	sinceID := strings.TrimSpace(input.SinceID)
	if sinceID == "" {
		sinceID = zeroUUID
	}
	if !isUUID(sinceID) {
		return PullResult{}, fmt.Errorf("%w: since_id must be a UUID", ErrValidation)
	}

	limit := clampLimit(input.Limit)
	now := time.Now().UTC()

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return PullResult{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	fullResync, err := ensureDeviceState(ctx, tx, deviceID)
	if err != nil {
		return PullResult{}, err
	}
	if fullResync {
		if _, err := tx.Exec(ctx, `
			UPDATE device_sync_state
			SET full_resync_required = false, updated_at = now()
			WHERE device_id = $1::uuid
		`, deviceID); err != nil {
			return PullResult{}, err
		}
		if err := tx.Commit(ctx); err != nil {
			return PullResult{}, err
		}
		return PullResult{
			Changes:            emptyChanges(),
			NextCursor:         Cursor{UpdatedAt: now, ID: zeroUUID},
			HasMore:            false,
			RequiresFullResync: true,
			ServerTime:         now,
		}, nil
	}

	if !isFullPull(since) && shouldForceResync(since, now) {
		cursor := Cursor{UpdatedAt: now, ID: zeroUUID}
		if err := saveDeviceCursor(ctx, tx, deviceID, cursor); err != nil {
			return PullResult{}, err
		}
		if err := tx.Commit(ctx); err != nil {
			return PullResult{}, err
		}
		return PullResult{
			Changes:            emptyChanges(),
			NextCursor:         cursor,
			HasMore:            false,
			RequiresFullResync: true,
			ServerTime:         now,
		}, nil
	}

	items, err := s.collect(ctx, tx, userID, since, sinceID, limit+1)
	if err != nil {
		return PullResult{}, err
	}

	hasMore := len(items) > limit
	if hasMore {
		items = items[:limit]
	}

	cursor := Cursor{UpdatedAt: since, ID: sinceID}
	if len(items) > 0 {
		last := items[len(items)-1]
		cursor = Cursor{UpdatedAt: last.updatedAt, ID: last.id}
	}

	if err := saveDeviceCursor(ctx, tx, deviceID, cursor); err != nil {
		return PullResult{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return PullResult{}, err
	}

	return PullResult{
		Changes:            buildChanges(items),
		NextCursor:         cursor,
		HasMore:            hasMore,
		RequiresFullResync: false,
		ServerTime:         now,
	}, nil
}

func (s *Service) collect(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	items := make([]changeItem, 0, fetch)
	pullers := []func(context.Context, queryer, string, time.Time, string, int) ([]changeItem, error){
		pullAccounts,
		pullTransactions,
		pullDebts,
		pullDebtRepayments,
		pullGoals,
		pullBudgets,
		pullRecurring,
		pullFavorites,
		pullCategories,
		pullRules,
		pullAdjustments,
	}
	for _, puller := range pullers {
		pulled, err := puller(ctx, q, userID, since, sinceID, fetch)
		if err != nil {
			return nil, err
		}
		items = append(items, pulled...)
	}

	sortItems(items)
	return items, nil
}

func sortItems(items []changeItem) {
	sort.SliceStable(items, func(i, j int) bool {
		if items[i].updatedAt.Equal(items[j].updatedAt) {
			return items[i].id < items[j].id
		}
		return items[i].updatedAt.Before(items[j].updatedAt)
	})
}

func buildChanges(items []changeItem) Changes {
	changes := emptyChanges()
	for _, item := range items {
		switch value := item.payload.(type) {
		case AccountChange:
			changes.Accounts = append(changes.Accounts, value)
		case TransactionChange:
			changes.Transactions = append(changes.Transactions, value)
		case DebtChange:
			changes.Debts = append(changes.Debts, value)
		case DebtRepaymentChange:
			changes.DebtRepayments = append(changes.DebtRepayments, value)
		case GoalChange:
			changes.Goals = append(changes.Goals, value)
		case BudgetChange:
			changes.Budgets = append(changes.Budgets, value)
		case RecurringChange:
			changes.RecurringTx = append(changes.RecurringTx, value)
		case FavoriteChange:
			changes.FavoriteTx = append(changes.FavoriteTx, value)
		case CategoryChange:
			changes.Categories = append(changes.Categories, value)
		case RuleChange:
			changes.UserClassificationRules = append(changes.UserClassificationRules, value)
		case AdjustmentChange:
			changes.BalanceAdjustments = append(changes.BalanceAdjustments, value)
		}
	}
	return changes
}

type queryer interface {
	Query(ctx context.Context, sql string, args ...any) (pgx.Rows, error)
}

func pullAccounts(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, name, type, balance_minor, credit_limit_minor,
			description, color, sort_order, created_at, updated_at,
			deleted_at, revision
		FROM accounts
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var change AccountChange
		if err := rows.Scan(
			&change.ID,
			&change.Name,
			&change.Type,
			&change.BalanceMinor,
			&change.CreditLimitMinor,
			&change.Description,
			&change.Color,
			&change.SortOrder,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullTransactions(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, type, amount_minor, account_id::text, target_account_id::text,
			category, note, occurred_on, spending_type, is_recurring,
			recurring_id::text, op_group_id::text, operation_id::text,
			reverses_transaction_id::text, created_at, updated_at, deleted_at, revision
		FROM tx
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var (
			change     TransactionChange
			occurredOn time.Time
		)
		if err := rows.Scan(
			&change.ID,
			&change.Type,
			&change.AmountMinor,
			&change.AccountID,
			&change.TargetAccountID,
			&change.Category,
			&change.Note,
			&occurredOn,
			&change.SpendingType,
			&change.IsRecurring,
			&change.RecurringID,
			&change.OpGroupID,
			&change.OperationID,
			&change.ReversesTransactionID,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		change.OccurredOn = occurredOn.Format("2006-01-02")
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullDebts(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, counterparty, direction, original_amount_minor,
			remaining_amount_minor, description, due_on, created_at,
			updated_at, deleted_at, revision
		FROM debts
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var (
			change DebtChange
			dueOn  pgtype.Date
		)
		if err := rows.Scan(
			&change.ID,
			&change.Counterparty,
			&change.Direction,
			&change.OriginalAmountMinor,
			&change.RemainingAmountMinor,
			&change.Description,
			&dueOn,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		if dueOn.Valid {
			value := dueOn.Time.Format("2006-01-02")
			change.DueOn = &value
		}
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullDebtRepayments(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			dr.id::text, dr.debt_id::text, dr.account_id::text, dr.amount_minor,
			dr.occurred_on, dr.note, dr.operation_id::text, dr.tx_id::text,
			dr.created_at
		FROM debt_repayments dr
		JOIN debts d ON d.id = dr.debt_id AND d.user_id = $1::uuid
		WHERE (dr.created_at, dr.id) > ($2::timestamptz, $3::uuid)
		ORDER BY dr.created_at ASC, dr.id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var (
			change     DebtRepaymentChange
			occurredOn time.Time
		)
		if err := rows.Scan(
			&change.ID,
			&change.DebtID,
			&change.AccountID,
			&change.AmountMinor,
			&occurredOn,
			&change.Note,
			&change.OperationID,
			&change.TxID,
			&change.CreatedAt,
		); err != nil {
			return nil, err
		}
		change.OccurredOn = occurredOn.Format("2006-01-02")
		change.UpdatedAt = change.CreatedAt
		change.Revision = 1
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullGoals(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, name, target_amount_minor, saved_amount_minor, target_on,
			description, icon, priority, status, include_in_total,
			created_at, updated_at, deleted_at, revision
		FROM goals
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var (
			change   GoalChange
			targetOn pgtype.Date
		)
		if err := rows.Scan(
			&change.ID,
			&change.Name,
			&change.TargetAmountMinor,
			&change.SavedAmountMinor,
			&targetOn,
			&change.Description,
			&change.Icon,
			&change.Priority,
			&change.Status,
			&change.IncludeInTotal,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		if targetOn.Valid {
			value := targetOn.Time.Format("2006-01-02")
			change.TargetOn = &value
		}
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullBudgets(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, category, limit_minor, account_id::text, is_active,
			warning_threshold_percent, created_at, updated_at, deleted_at, revision
		FROM budgets
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var change BudgetChange
		if err := rows.Scan(
			&change.ID,
			&change.Category,
			&change.LimitMinor,
			&change.AccountID,
			&change.IsActive,
			&change.WarningThresholdPercent,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullRecurring(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, type, amount_minor, category, account_id::text, frequency,
			start_on, end_on, next_run_on, last_run_on, is_active, note,
			spending_type, created_at, updated_at, deleted_at, revision
		FROM recurring_tx
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var (
			change    RecurringChange
			startOn   time.Time
			endOn     pgtype.Date
			nextRunOn time.Time
			lastRunOn pgtype.Date
		)
		if err := rows.Scan(
			&change.ID,
			&change.Type,
			&change.AmountMinor,
			&change.Category,
			&change.AccountID,
			&change.Frequency,
			&startOn,
			&endOn,
			&nextRunOn,
			&lastRunOn,
			&change.IsActive,
			&change.Note,
			&change.SpendingType,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		change.StartOn = startOn.Format("2006-01-02")
		change.NextRunOn = nextRunOn.Format("2006-01-02")
		if endOn.Valid {
			value := endOn.Time.Format("2006-01-02")
			change.EndOn = &value
		}
		if lastRunOn.Valid {
			value := lastRunOn.Time.Format("2006-01-02")
			change.LastRunOn = &value
		}
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullFavorites(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, name, type, amount_minor, category, account_id::text,
			note, spending_type, created_at, updated_at, deleted_at, revision
		FROM favorite_tx
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var change FavoriteChange
		if err := rows.Scan(
			&change.ID,
			&change.Name,
			&change.Type,
			&change.AmountMinor,
			&change.Category,
			&change.AccountID,
			&change.Note,
			&change.SpendingType,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullCategories(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, name, type, icon, color, sort_order,
			created_at, updated_at, deleted_at, revision
		FROM categories
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var change CategoryChange
		if err := rows.Scan(
			&change.ID,
			&change.Name,
			&change.Type,
			&change.Icon,
			&change.Color,
			&change.SortOrder,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullRules(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			id::text, pattern, category, spending_type, created_at, updated_at,
			deleted_at, revision
		FROM user_classification_rules
		WHERE user_id = $1::uuid
		  AND (updated_at, id) > ($2::timestamptz, $3::uuid)
		ORDER BY updated_at ASC, id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var change RuleChange
		if err := rows.Scan(
			&change.ID,
			&change.Pattern,
			&change.Category,
			&change.SpendingType,
			&change.CreatedAt,
			&change.UpdatedAt,
			&change.DeletedAt,
			&change.Revision,
		); err != nil {
			return nil, err
		}
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func pullAdjustments(ctx context.Context, q queryer, userID string, since time.Time, sinceID string, fetch int) ([]changeItem, error) {
	rows, err := q.Query(ctx, `
		SELECT
			ba.id::text, ba.account_id::text, ba.operation_id::text,
			ba.amount_minor, ba.reason, ba.created_at
		FROM balance_adjustments ba
		JOIN accounts a ON a.id = ba.account_id AND a.user_id = $1::uuid
		WHERE (ba.created_at, ba.id) > ($2::timestamptz, $3::uuid)
		ORDER BY ba.created_at ASC, ba.id ASC
		LIMIT $4
	`, userID, since, sinceID, fetch)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	items := make([]changeItem, 0, fetch)
	for rows.Next() {
		var change AdjustmentChange
		if err := rows.Scan(
			&change.ID,
			&change.AccountID,
			&change.OperationID,
			&change.AmountMinor,
			&change.Reason,
			&change.CreatedAt,
		); err != nil {
			return nil, err
		}
		change.UpdatedAt = change.CreatedAt
		change.Revision = 1
		items = append(items, changeItem{updatedAt: change.UpdatedAt, id: change.ID, payload: change})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return items, nil
}

func ensureDeviceState(ctx context.Context, tx pgx.Tx, deviceID string) (bool, error) {
	var fullResync bool
	err := tx.QueryRow(ctx, `
		SELECT full_resync_required
		FROM device_sync_state
		WHERE device_id = $1::uuid
		FOR UPDATE
	`, deviceID).Scan(&fullResync)
	if errors.Is(err, pgx.ErrNoRows) {
		err = tx.QueryRow(ctx, `
			INSERT INTO device_sync_state (device_id)
			VALUES ($1::uuid)
			ON CONFLICT (device_id) DO UPDATE
			SET updated_at = device_sync_state.updated_at
			RETURNING full_resync_required
		`, deviceID).Scan(&fullResync)
	}
	if err != nil {
		return false, err
	}
	return fullResync, nil
}

func saveDeviceCursor(ctx context.Context, tx pgx.Tx, deviceID string, cursor Cursor) error {
	_, err := tx.Exec(ctx, `
		INSERT INTO device_sync_state (device_id, last_pulled_at, last_pulled_id, updated_at)
		VALUES ($1::uuid, $2::timestamptz, $3::uuid, now())
		ON CONFLICT (device_id) DO UPDATE
		SET last_pulled_at = EXCLUDED.last_pulled_at,
		    last_pulled_id = EXCLUDED.last_pulled_id,
		    updated_at = now()
	`, deviceID, cursor.UpdatedAt, cursor.ID)
	return err
}

func clampLimit(value int) int {
	if value <= 0 {
		return DefaultLimit
	}
	if value > MaxLimit {
		return MaxLimit
	}
	return value
}

func isFullPull(since time.Time) bool {
	return !since.After(epoch)
}

func shouldForceResync(since, now time.Time) bool {
	return since.Before(now.Add(-resyncWindow))
}

func isUUID(value string) bool {
	if len(value) != 36 {
		return false
	}
	for i := 0; i < len(value); i++ {
		switch i {
		case 8, 13, 18, 23:
			if value[i] != '-' {
				return false
			}
		default:
			char := value[i]
			if !((char >= '0' && char <= '9') ||
				(char >= 'a' && char <= 'f') ||
				(char >= 'A' && char <= 'F')) {
				return false
			}
		}
	}
	return true
}
