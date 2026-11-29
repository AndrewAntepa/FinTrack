package recurring

import "testing"

func TestNormalizeFrequencyAndType(t *testing.T) {
	for _, value := range []string{"daily", "weekly", "monthly", "yearly", " MONTHLY "} {
		if _, err := normalizeFrequency(value); err != nil {
			t.Fatalf("normalizeFrequency(%q) error = %v", value, err)
		}
	}
	if _, err := normalizeFrequency("hourly"); err == nil {
		t.Fatal("normalizeFrequency(hourly) error = nil, want error")
	}

	for _, value := range []string{"expense", "income", " INCOME "} {
		if _, err := normalizeType(value); err != nil {
			t.Fatalf("normalizeType(%q) error = %v", value, err)
		}
	}
	if _, err := normalizeType("transfer"); err == nil {
		t.Fatal("normalizeType(transfer) error = nil, want error")
	}
}

func TestNormalizeSpendingType(t *testing.T) {
	for _, value := range []string{"necessary", "wants", "impulsive", "regular", " WANTS "} {
		pointer := value
		if _, err := normalizeOptionalSpendingType(&pointer); err != nil {
			t.Fatalf("normalizeOptionalSpendingType(%q) error = %v", value, err)
		}
	}
	blank := " "
	if value, err := normalizeOptionalSpendingType(&blank); err != nil || value != nil {
		t.Fatalf("normalizeOptionalSpendingType blank = %v, %v", value, err)
	}
	invalid := "unknown"
	if _, err := normalizeOptionalSpendingType(&invalid); err == nil {
		t.Fatal("normalizeOptionalSpendingType invalid error = nil, want error")
	}
}

func TestNormalizeBoolFilter(t *testing.T) {
	if value, err := normalizeBoolFilter("true"); err != nil || !value {
		t.Fatalf("normalizeBoolFilter(true) = %v, %v", value, err)
	}
	if value, err := normalizeBoolFilter(" FALSE "); err != nil || value {
		t.Fatalf("normalizeBoolFilter(false) = %v, %v", value, err)
	}
	if _, err := normalizeBoolFilter("maybe"); err == nil {
		t.Fatal("normalizeBoolFilter(maybe) error = nil, want error")
	}
}

func TestNormalizeDate(t *testing.T) {
	if value, err := normalizeDate("2026-12-01"); err != nil || value != "2026-12-01" {
		t.Fatalf("normalizeDate = %q, %v", value, err)
	}
	if _, err := normalizeDate("01.12.2026"); err == nil {
		t.Fatal("normalizeDate invalid error = nil, want error")
	}
}
