package recurring

import (
	"testing"
	"time"
)

func date(t *testing.T, value string) time.Time {
	t.Helper()
	parsed, err := time.Parse("2006-01-02", value)
	if err != nil {
		t.Fatalf("parse date %q: %v", value, err)
	}
	return parsed
}

func TestNextRunDateDailyWeekly(t *testing.T) {
	start := date(t, "2026-11-23")

	if got := nextRunDate("daily", start, start); !got.Equal(date(t, "2026-11-24")) {
		t.Fatalf("daily = %s, want 2026-11-24", got.Format("2006-01-02"))
	}
	if got := nextRunDate("weekly", start, start); !got.Equal(date(t, "2026-11-30")) {
		t.Fatalf("weekly = %s, want 2026-11-30", got.Format("2006-01-02"))
	}
}

func TestNextRunDateMonthlyAnchor(t *testing.T) {
	start := date(t, "2026-01-31")

	cases := []struct {
		current string
		want    string
	}{
		{"2026-01-31", "2026-02-28"},
		{"2026-02-28", "2026-03-31"},
		{"2026-03-31", "2026-04-30"},
		{"2026-04-30", "2026-05-31"},
		{"2026-05-31", "2026-06-30"},
	}
	for _, testCase := range cases {
		got := nextRunDate("monthly", start, date(t, testCase.current))
		if got.Format("2006-01-02") != testCase.want {
			t.Fatalf("monthly from %s = %s, want %s", testCase.current, got.Format("2006-01-02"), testCase.want)
		}
	}

	leapStart := date(t, "2024-01-31")
	if got := nextRunDate("monthly", leapStart, leapStart); got.Format("2006-01-02") != "2024-02-29" {
		t.Fatalf("leap monthly = %s, want 2024-02-29", got.Format("2006-01-02"))
	}
	if got := nextRunDate("monthly", leapStart, date(t, "2024-02-29")); got.Format("2006-01-02") != "2024-03-31" {
		t.Fatalf("leap monthly March = %s, want 2024-03-31", got.Format("2006-01-02"))
	}
}

func TestNextRunDateYearlyLeap(t *testing.T) {
	start := date(t, "2024-02-29")

	cases := []struct {
		current string
		want    string
	}{
		{"2024-02-29", "2025-02-28"},
		{"2025-02-28", "2026-02-28"},
		{"2026-02-28", "2027-02-28"},
		{"2027-02-28", "2028-02-29"},
	}
	for _, testCase := range cases {
		got := nextRunDate("yearly", start, date(t, testCase.current))
		if got.Format("2006-01-02") != testCase.want {
			t.Fatalf("yearly from %s = %s, want %s", testCase.current, got.Format("2006-01-02"), testCase.want)
		}
	}
}

func TestRecurringOperationID(t *testing.T) {
	occurredOn := date(t, "2026-11-23")
	first := recurringOperationID("00000000-0000-4000-8000-000000000001", occurredOn)
	second := recurringOperationID("00000000-0000-4000-8000-000000000001", occurredOn)
	if first != second {
		t.Fatalf("operation id is not deterministic: %q vs %q", first, second)
	}
	if len(first) != 36 || first[14] != '5' {
		t.Fatalf("unexpected UUID v5 format: %q", first)
	}
	other := recurringOperationID("00000000-0000-4000-8000-000000000001", date(t, "2026-11-24"))
	if first == other {
		t.Fatal("operation id should change with occurred_on")
	}
}
