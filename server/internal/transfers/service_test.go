package transfers

import (
	"strings"
	"testing"
)

func TestUUIDv5Deterministic(t *testing.T) {
	first := uuidv5("00000000-0000-0000-0000-000000000001:out")
	second := uuidv5("00000000-0000-0000-0000-000000000001:out")
	other := uuidv5("00000000-0000-0000-0000-000000000001:in")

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

func TestNormalizeGroupID(t *testing.T) {
	value := "00000000-0000-4000-8000-000000000001"
	groupID, err := normalizeGroupID(&value, "00000000-0000-4000-8000-000000000002")
	if err != nil {
		t.Fatalf("normalizeGroupID error = %v", err)
	}
	if groupID != value {
		t.Fatalf("groupID = %q, want %q", groupID, value)
	}

	empty := " "
	fallback := "00000000-0000-4000-8000-000000000003"
	groupID, err = normalizeGroupID(&empty, fallback)
	if err != nil {
		t.Fatalf("normalizeGroupID blank error = %v", err)
	}
	if groupID != fallback {
		t.Fatalf("blank groupID = %q, want fallback %q", groupID, fallback)
	}

	invalid := "not-a-uuid"
	if _, err := normalizeGroupID(&invalid, fallback); err == nil {
		t.Fatal("normalizeGroupID invalid error = nil, want error")
	}
}

func TestNormalizeDateAndOptionalString(t *testing.T) {
	value, err := normalizeDate("2026-11-22")
	if err != nil || value != "2026-11-22" {
		t.Fatalf("normalizeDate = %q, %v", value, err)
	}
	if _, err := normalizeDate("22.11.2026"); err == nil {
		t.Fatal("normalizeDate invalid error = nil, want error")
	}

	note := "  hello  "
	normalized := normalizeOptionalString(&note)
	if normalized == nil || *normalized != "hello" {
		t.Fatalf("normalizeOptionalString = %v", normalized)
	}
	blank := "   "
	if normalizeOptionalString(&blank) != nil {
		t.Fatal("normalizeOptionalString blank != nil")
	}
}
