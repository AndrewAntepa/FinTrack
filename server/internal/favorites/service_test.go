package favorites

import "testing"

func TestNormalizeType(t *testing.T) {
	for _, value := range []string{"expense", "income", " EXPENSE "} {
		if _, err := normalizeType(value); err != nil {
			t.Fatalf("normalizeType(%q) error = %v", value, err)
		}
	}
	if _, err := normalizeType("transfer"); err == nil {
		t.Fatal("normalizeType(transfer) error = nil, want error")
	}
}

func TestNormalizeSpendingType(t *testing.T) {
	for _, value := range []string{"necessary", "wants", "impulsive", "regular"} {
		pointer := value
		if _, err := normalizeOptionalSpendingType(&pointer); err != nil {
			t.Fatalf("normalizeOptionalSpendingType(%q) error = %v", value, err)
		}
	}
	blank := ""
	if value, err := normalizeOptionalSpendingType(&blank); err != nil || value != nil {
		t.Fatalf("normalizeOptionalSpendingType blank = %v, %v", value, err)
	}
}

func TestNullableUUID(t *testing.T) {
	if nullableUUID("") != nil {
		t.Fatal("nullableUUID empty = non-nil, want nil")
	}
	value := "00000000-0000-4000-8000-000000000001"
	if pointer := nullableUUID(value); pointer == nil || *pointer != value {
		t.Fatalf("nullableUUID = %v", pointer)
	}
}
