package main

import (
	"errors"
	"strings"
	"testing"
)

func TestRedactErrorRemovesPasswordAndURL(t *testing.T) {
	databaseURL := "postgres://fintrack:super_secret@db:5432/fintrack?sslmode=disable"
	err := errors.New("failed to connect: " + databaseURL + " password=super_secret")

	got := redactError(err, databaseURL)
	if strings.Contains(got, "super_secret") {
		t.Fatalf("redacted error still contains password: %q", got)
	}
	if strings.Contains(got, databaseURL) {
		t.Fatalf("redacted error still contains database URL: %q", got)
	}
}
