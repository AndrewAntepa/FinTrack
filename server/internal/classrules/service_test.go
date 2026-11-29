package classrules

import "testing"

func TestNormalizeSpendingType(t *testing.T) {
	for _, value := range []string{"necessary", "wants", "impulsive", "regular", " REGULAR "} {
		normalized, err := normalizeSpendingType(value)
		if err != nil {
			t.Fatalf("normalizeSpendingType(%q) error = %v", value, err)
		}
		if normalized == "" {
			t.Fatalf("normalizeSpendingType(%q) returned empty", value)
		}
	}
	if _, err := normalizeSpendingType("unknown"); err == nil {
		t.Fatal("normalizeSpendingType(unknown) error = nil, want error")
	}
}

func TestIsUUID(t *testing.T) {
	if !isUUID("00000000-0000-4000-8000-000000000001") {
		t.Fatal("expected valid UUID")
	}
	if isUUID("not-a-uuid") {
		t.Fatal("expected invalid UUID")
	}
}
