package goals

import "testing"

func TestNormalizePriorityStatusAndDate(t *testing.T) {
	for _, value := range []string{"low", "medium", "high", " HIGH "} {
		if _, err := normalizePriority(value); err != nil {
			t.Fatalf("normalizePriority(%q) error = %v", value, err)
		}
	}
	if value, err := normalizePriority(""); err != nil || value != "medium" {
		t.Fatalf("normalizePriority(empty) = %q, %v", value, err)
	}
	if _, err := normalizePriority("urgent"); err == nil {
		t.Fatal("normalizePriority(urgent) error = nil, want error")
	}

	for _, value := range []string{"active", "completed", " ACTIVE "} {
		if _, err := normalizeStatus(value); err != nil {
			t.Fatalf("normalizeStatus(%q) error = %v", value, err)
		}
	}
	if _, err := normalizeStatus("archived"); err == nil {
		t.Fatal("normalizeStatus(archived) error = nil, want error")
	}

	if value, err := normalizeDate("2026-11-22"); err != nil || value != "2026-11-22" {
		t.Fatalf("normalizeDate = %q, %v", value, err)
	}
	if _, err := normalizeDate("22.11.2026"); err == nil {
		t.Fatal("normalizeDate invalid error = nil, want error")
	}
}

func TestStatusFor(t *testing.T) {
	if statusFor(0, 100) != "active" {
		t.Fatal("expected active for 0/100")
	}
	if statusFor(100, 100) != "completed" {
		t.Fatal("expected completed for 100/100")
	}
	if statusFor(150, 100) != "completed" {
		t.Fatal("expected completed for 150/100")
	}
}

func TestNormalizeOptionalDate(t *testing.T) {
	value := "2027-01-01"
	normalized, err := normalizeOptionalDate(&value)
	if err != nil || normalized == nil || *normalized != value {
		t.Fatalf("normalizeOptionalDate = %v, %v", normalized, err)
	}
	blank := " "
	normalized, err = normalizeOptionalDate(&blank)
	if err != nil || normalized != nil {
		t.Fatalf("normalizeOptionalDate blank = %v, %v", normalized, err)
	}
}
