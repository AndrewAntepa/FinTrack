package budgets

import "testing"

func TestNormalizeOptionalString(t *testing.T) {
	value := " 00000000-0000-4000-8000-000000000001 "
	normalized, err := normalizeOptionalString(&value)
	if err != nil || normalized == nil || *normalized != "00000000-0000-4000-8000-000000000001" {
		t.Fatalf("normalizeOptionalString = %v, %v", normalized, err)
	}

	blank := "  "
	normalized, err = normalizeOptionalString(&blank)
	if err != nil || normalized != nil {
		t.Fatalf("normalizeOptionalString blank = %v, %v", normalized, err)
	}

	invalid := "not-a-uuid"
	if _, err := normalizeOptionalString(&invalid); err == nil {
		t.Fatal("normalizeOptionalString invalid error = nil, want error")
	}
}

func TestIsUUID(t *testing.T) {
	if !isUUID("00000000-0000-4000-8000-000000000001") {
		t.Fatal("expected valid UUID")
	}
	if isUUID("00000000-0000-4000-8000") {
		t.Fatal("expected invalid UUID")
	}
	if isUUID("zzzzzzzz-0000-4000-8000-000000000001") {
		t.Fatal("expected invalid UUID characters")
	}
}
