package accounts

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

func TestIsUUID(t *testing.T) {
	valid := []string{
		"00000000-0000-0000-0000-000000000001",
		"ABCDEF12-3456-7890-ABCD-EF1234567890",
	}
	for _, value := range valid {
		if !isUUID(value) {
			t.Fatalf("isUUID(%q) = false, want true", value)
		}
	}

	invalid := []string{
		"",
		"not-a-uuid",
		"00000000-0000-0000-0000-00000000000",
		"00000000-0000-0000-0000-00000000000Z",
		"000000000000000000000000000000000000",
	}
	for _, value := range invalid {
		if isUUID(value) {
			t.Fatalf("isUUID(%q) = true, want false", value)
		}
	}
}

func TestValidType(t *testing.T) {
	for _, value := range []string{"bank", "card", "credit_card", "cash", "savings", "other"} {
		if !validType(value) {
			t.Fatalf("validType(%q) = false, want true", value)
		}
	}
	for _, value := range []string{"", "credit", "BANK", "investment"} {
		if validType(value) {
			t.Fatalf("validType(%q) = true, want false", value)
		}
	}
}

func TestFormatUUID(t *testing.T) {
	var bytes [16]byte
	for i := range bytes {
		bytes[i] = byte(i)
	}
	value := formatUUID(bytes)
	if len(value) != 36 {
		t.Fatalf("formatUUID length = %d, want 36", len(value))
	}
	if value[8] != '-' || value[13] != '-' || value[18] != '-' || value[23] != '-' {
		t.Fatalf("formatUUID = %q, missing hyphens", value)
	}
}
