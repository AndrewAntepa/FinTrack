package recurring

import (
	"context"
	"crypto/sha1"
	"errors"
	"log/slog"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"
)

// ErrAccountNotFound is declared in service.go and reused by the generator.

var recurringUUIDNamespace = [16]byte{
	0x6b, 0xa7, 0xb8, 0x10,
	0x9d, 0xad,
	0x11, 0xd1,
	0x80, 0xb4,
	0x00, 0xc0, 0x4f, 0xd4, 0x30, 0xc8,
}

// Generator creates due recurring transactions.
type Generator struct {
	pool   *pgxpool.Pool
	logger *slog.Logger
}

func NewGenerator(pool *pgxpool.Pool, logger *slog.Logger) *Generator {
	if logger == nil {
		logger = slog.Default()
	}
	return &Generator{pool: pool, logger: logger}
}

type recurringJob struct {
	UserID       string
	Type         string
	AmountMinor  int64
	Category     string
	AccountID    string
	Frequency    string
	StartOn      time.Time
	EndOn        pgtype.Date
	NextRunOn    time.Time
	IsActive     bool
	DeletedAt    *time.Time
	Note         *string
	SpendingType *string
}

// RunOnce generates at most one occurrence per due recurring template.
func (g *Generator) RunOnce(ctx context.Context, today time.Time) (int, int, error) {
	day := dateOnly(today)

	rows, err := g.pool.Query(ctx, `
		SELECT id::text
		FROM recurring_tx
		WHERE is_active = true
		  AND deleted_at IS NULL
		  AND next_run_on <= $1::date
		ORDER BY next_run_on ASC, id ASC
	`, day)
	if err != nil {
		return 0, 0, err
	}

	ids := make([]string, 0)
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			rows.Close()
			return 0, 0, err
		}
		ids = append(ids, id)
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return 0, 0, err
	}
	rows.Close()

	generated := 0
	skipped := 0
	for _, id := range ids {
		created, err := g.generateOne(ctx, id, day)
		if err != nil {
			return generated, skipped, err
		}
		if created {
			generated++
		} else {
			skipped++
		}
	}
	return generated, skipped, nil
}

func (g *Generator) generateOne(ctx context.Context, recurringID string, today time.Time) (bool, error) {
	tx, err := g.pool.Begin(ctx)
	if err != nil {
		return false, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	var job recurringJob
	err = tx.QueryRow(ctx, `
		SELECT
			user_id::text, type, amount_minor, category, account_id::text,
			frequency, start_on, end_on, next_run_on, is_active, deleted_at,
			note, spending_type
		FROM recurring_tx
		WHERE id = $1::uuid
		FOR UPDATE
	`, recurringID).Scan(
		&job.UserID,
		&job.Type,
		&job.AmountMinor,
		&job.Category,
		&job.AccountID,
		&job.Frequency,
		&job.StartOn,
		&job.EndOn,
		&job.NextRunOn,
		&job.IsActive,
		&job.DeletedAt,
		&job.Note,
		&job.SpendingType,
	)
	if errors.Is(err, pgx.ErrNoRows) {
		return false, nil
	}
	if err != nil {
		return false, err
	}

	occurredOn := dateOnly(job.NextRunOn)
	if !job.IsActive || job.DeletedAt != nil || occurredOn.After(today) {
		return false, nil
	}

	operationID := recurringOperationID(recurringID, occurredOn)
	var exists bool
	if err := tx.QueryRow(ctx, `
		SELECT EXISTS(SELECT 1 FROM tx WHERE operation_id = $1::uuid)
	`, operationID).Scan(&exists); err != nil {
		return false, err
	}
	if exists {
		return false, nil
	}

	var txID string
	err = tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, type, amount_minor, category, note,
			occurred_on, spending_type, is_recurring, recurring_id, operation_id
		)
		VALUES (
			$1::uuid, $2::uuid, $3, $4, $5, $6,
			$7::date, $8, true, $9::uuid, $10::uuid
		)
		RETURNING id::text
	`, job.UserID, job.AccountID, job.Type, job.AmountMinor, job.Category, job.Note,
		occurredOn, job.SpendingType, recurringID, operationID).Scan(&txID)
	if err != nil {
		return false, err
	}

	delta := job.AmountMinor
	if job.Type == "expense" {
		delta = -job.AmountMinor
	}
	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid
	`, delta, job.AccountID, job.UserID)
	if err != nil {
		return false, err
	}
	if tag.RowsAffected() != 1 {
		return false, ErrAccountNotFound
	}

	nextRun := nextRunDate(job.Frequency, dateOnly(job.StartOn), occurredOn)
	isActive := true
	if job.EndOn.Valid && nextRun.After(dateOnly(job.EndOn.Time)) {
		isActive = false
	}

	if _, err := tx.Exec(ctx, `
		UPDATE recurring_tx
		SET last_run_on = $1::date,
		    next_run_on = $2::date,
		    is_active = $3,
		    updated_at = now(),
		    revision = revision + 1
		WHERE id = $4::uuid
	`, occurredOn, nextRun, isActive, recurringID); err != nil {
		return false, err
	}

	if err := tx.Commit(ctx); err != nil {
		return false, err
	}

	g.logger.Info("recurring_generated",
		"event", "recurring_generated",
		"recurring_id", recurringID,
		"tx_id", txID,
		"occurred_on", occurredOn.Format("2006-01-02"),
	)
	return true, nil
}

// nextRunDate advances an occurrence using the original start date as the
// anchor so that month-end dates do not drift (e.g. Jan 31 -> Feb 28 -> Mar 31).
func nextRunDate(frequency string, startOn, current time.Time) time.Time {
	start := dateOnly(startOn)
	current = dateOnly(current)

	switch frequency {
	case "daily":
		return current.AddDate(0, 0, 1)
	case "weekly":
		return current.AddDate(0, 0, 7)
	case "monthly":
		months := (current.Year()-start.Year())*12 + int(current.Month()) - int(start.Month()) + 1
		return addMonthsClamped(start, months)
	case "yearly":
		years := current.Year() - start.Year() + 1
		return addYearsClamped(start, years)
	default:
		return current.AddDate(0, 1, 0)
	}
}

func addMonthsClamped(base time.Time, months int) time.Time {
	year := base.Year()
	month := int(base.Month()) - 1 + months
	year += month / 12
	month %= 12
	if month < 0 {
		month += 12
		year--
	}

	first := time.Date(year, time.Month(month+1), 1, 0, 0, 0, 0, time.UTC)
	lastDay := first.AddDate(0, 1, -1).Day()
	day := base.Day()
	if day > lastDay {
		day = lastDay
	}
	return time.Date(year, time.Month(month+1), day, 0, 0, 0, 0, time.UTC)
}

func addYearsClamped(base time.Time, years int) time.Time {
	year := base.Year() + years
	month := base.Month()
	lastDay := time.Date(year, month+1, 0, 0, 0, 0, 0, time.UTC).Day()
	day := base.Day()
	if day > lastDay {
		day = lastDay
	}
	return time.Date(year, month, day, 0, 0, 0, 0, time.UTC)
}

func dateOnly(value time.Time) time.Time {
	year, month, day := value.Date()
	return time.Date(year, month, day, 0, 0, 0, 0, time.UTC)
}

func recurringOperationID(recurringID string, occurredOn time.Time) string {
	name := recurringID + ":" + occurredOn.Format("2006-01-02")
	hash := sha1.New()
	_, _ = hash.Write(recurringUUIDNamespace[:])
	_, _ = hash.Write([]byte(name))
	sum := hash.Sum(nil)

	var bytes [16]byte
	copy(bytes[:], sum[:16])
	bytes[6] = (bytes[6] & 0x0f) | 0x50
	bytes[8] = (bytes[8] & 0x3f) | 0x80

	const hex = "0123456789abcdef"
	output := make([]byte, 36)
	index := 0
	for i := 0; i < 16; i++ {
		if i == 4 || i == 6 || i == 8 || i == 10 {
			output[index] = '-'
			index++
		}
		output[index] = hex[bytes[i]>>4]
		output[index+1] = hex[bytes[i]&0x0f]
		index += 2
	}
	return string(output)
}
