package debts

import (
	"strings"
	"testing"
)

func TestUUIDv5Deterministic(t *testing.T) {
	first := uuidv5("00000000-0000-0000-0000-000000000001:debt_repayment")
	second := uuidv5("00000000-0000-0000-0000-000000000001:debt_repayment")
	other := uuidv5("00000000-0000-0000-0000-000000000002:debt_repayment")

	if first != second {
		t.Fatalf("uuidv5 is not deterministic: %q vs %q", first, second)
	}
	if first == other {
		t.Fatalf("different names produced the same UUID: %q", first)
	}
	if !isUUID(first) {
		t.Fatalf("uuidv5 = %q, not a UUID", first)
	}
	if first[14] != '5' {
		t.Fatalf("uuidv5 version nibble = %c, want 5", first[14])
	}
	if !strings.ContainsRune("89ab", rune(first[19])) {
		t.Fatalf("uuidv5 variant nibble = %c, want 8/9/a/b", first[19])
	}
}

func TestNormalizeDirection(t *testing.T) {
	for _, value := range []string{"i_owe", "owed_to_me", " I_OWE "} {
		if _, err := normalizeDirection(value); err != nil {
			t.Fatalf("normalizeDirection(%q) error = %v", value, err)
		}
	}
	for _, value := range []string{"", "owe", "owed"} {
		if _, err := normalizeDirection(value); err == nil {
			t.Fatalf("normalizeDirection(%q) error = nil, want error", value)
		}
	}
}

func TestNormalizeDates(t *testing.T) {
	value, err := normalizeDate("2026-11-22")
	if err != nil || value != "2026-11-22" {
		t.Fatalf("normalizeDate = %q, %v", value, err)
	}
	if _, err := normalizeDate("22.11.2026"); err == nil {
		t.Fatal("normalizeDate invalid error = nil, want error")
	}

	due := "2027-01-01"
	normalized, err := normalizeOptionalDate(&due)
	if err != nil || normalized == nil || *normalized != due {
		t.Fatalf("normalizeOptionalDate = %v, %v", normalized, err)
	}
	blank := "  "
	normalized, err = normalizeOptionalDate(&blank)
	if err != nil || normalized != nil {
		t.Fatalf("normalizeOptionalDate blank = %v, %v", normalized, err)
	}
}
