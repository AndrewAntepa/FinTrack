package transactions

import (
	"strings"
	"testing"
)

func TestNewUUIDv7(t *testing.T) {
	seen := make(map[string]bool)

	for i := 0; i < 100; i++ {
		value, err := newUUIDv7()
		if err != nil {
			t.Fatalf("newUUIDv7() error = %v", err)
		}
		if !isUUID(value) {
			t.Fatalf("newUUIDv7() = %q, not a UUID", value)
		}
		if value[14] != '7' {
			t.Fatalf("newUUIDv7() = %q, version nibble = %c, want 7", value, value[14])
		}
		if !strings.ContainsRune("89ab", rune(value[19])) {
			t.Fatalf("newUUIDv7() = %q, variant nibble = %c, want 8/9/a/b", value, value[19])
		}
		seen[value] = true
	}

	if len(seen) < 95 {
		t.Fatalf("newUUIDv7() produced too many duplicates: unique=%d", len(seen))
	}
}

func TestNormalizeDate(t *testing.T) {
	value, err := normalizeDate("2026-11-22")
	if err != nil {
		t.Fatalf("normalizeDate() error = %v", err)
	}
	if value != "2026-11-22" {
		t.Fatalf("normalizeDate() = %q", value)
	}

	for _, invalid := range []string{"", "2026-13-01", "22.11.2026", "not-a-date"} {
		if _, err := normalizeDate(invalid); err == nil {
			t.Fatalf("normalizeDate(%q) error = nil, want error", invalid)
		}
	}
}

func TestNormalizeSpendingType(t *testing.T) {
	for _, value := range []string{"necessary", "wants", "impulsive", "regular", " NECESSARY "} {
		normalized, err := normalizeSpendingType(&value)
		if err != nil {
			t.Fatalf("normalizeSpendingType(%q) error = %v", value, err)
		}
		if normalized == nil {
			t.Fatalf("normalizeSpendingType(%q) = nil, want value", value)
		}
	}

	invalid := "other"
	if _, err := normalizeSpendingType(&invalid); err == nil {
		t.Fatal("normalizeSpendingType(other) error = nil, want error")
	}

	empty := " "
	normalized, err := normalizeSpendingType(&empty)
	if err != nil || normalized != nil {
		t.Fatalf("normalizeSpendingType(blank) = %v, %v; want nil, nil", normalized, err)
	}
}

func TestBalanceDeltaAndOppositeType(t *testing.T) {
	if balanceDelta("expense", 100) != -100 {
		t.Fatal("expense delta must be negative")
	}
	if balanceDelta("income", 100) != 100 {
		t.Fatal("income delta must be positive")
	}
	if oppositeType("expense") != "income" || oppositeType("income") != "expense" {
		t.Fatal("oppositeType returns wrong value")
	}
}

func TestIsUUID(t *testing.T) {
	if !isUUID("00000000-0000-4000-8000-000000000001") {
		t.Fatal("valid UUID rejected")
	}
	for _, invalid := range []string{"", "not-a-uuid", "00000000-0000-4000-8000-00000000000Z"} {
		if isUUID(invalid) {
			t.Fatalf("invalid UUID accepted: %q", invalid)
		}
	}
}
