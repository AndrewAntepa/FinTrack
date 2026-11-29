package auth

import (
	"strings"
	"testing"
)

func TestGenerateCode(t *testing.T) {
	seen := make(map[string]bool)

	for i := 0; i < 200; i++ {
		code, err := GenerateCode()
		if err != nil {
			t.Fatalf("GenerateCode() error = %v", err)
		}
		if len(code) != pairingCodeLength {
			t.Fatalf("code length = %d, want %d", len(code), pairingCodeLength)
		}
		for _, char := range code {
			if !strings.ContainsRune(pairingCodeAlphabet, char) {
				t.Fatalf("code %q contains invalid character %q", code, char)
			}
		}
		if strings.ContainsAny(code, "0O1IL") {
			t.Fatalf("code %q contains ambiguous character", code)
		}
		seen[code] = true
	}

	if len(seen) < 190 {
		t.Fatalf("generated too many duplicate codes: unique=%d", len(seen))
	}
}

func TestValidPlatform(t *testing.T) {
	for _, platform := range []string{"android", "pc", "other", "ANDROID", " PC "} {
		if !ValidPlatform(platform) {
			t.Fatalf("ValidPlatform(%q) = false, want true", platform)
		}
	}
	for _, platform := range []string{"", "ios", "desktop", "web"} {
		if ValidPlatform(platform) {
			t.Fatalf("ValidPlatform(%q) = true, want false", platform)
		}
	}
}
