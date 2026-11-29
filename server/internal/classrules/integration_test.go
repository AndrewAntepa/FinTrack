package classrules

import (
	"context"
	"errors"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/db"
)

const (
	testUserA = "00000000-0000-0000-0000-000000000037"
	testUserB = "00000000-0000-0000-0000-000000000038"
)

func TestClassRulesServiceIntegration(t *testing.T) {
	databaseURL := strings.TrimSpace(os.Getenv("TEST_DATABASE_URL"))
	if databaseURL == "" {
		t.Skip("TEST_DATABASE_URL is not set; skipping real database test")
	}

	if err := db.RunMigrations(databaseURL, "up"); err != nil {
		t.Fatalf("run migrations: %v", err)
	}

	ctx := context.Background()
	database, err := db.Open(ctx, databaseURL, 5*time.Second, 5*time.Second)
	if err != nil {
		t.Fatalf("open database: %v", err)
	}
	t.Cleanup(func() {
		database.Close()
	})

	cleanup := func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()

		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM user_classification_rules WHERE user_id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
		_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM users WHERE id IN ($1::uuid, $2::uuid)`, testUserA, testUserB)
	}
	cleanup()
	t.Cleanup(cleanup)

	if _, err := database.Pool().Exec(ctx, `
		INSERT INTO users (id) VALUES ($1::uuid), ($2::uuid)
		ON CONFLICT (id) DO NOTHING
	`, testUserA, testUserB); err != nil {
		t.Fatalf("create test users: %v", err)
	}

	service := NewService(database.Pool())

	rule, err := service.Create(ctx, testUserA, CreateInput{
		Pattern:      "coffee",
		Category:     "Food",
		SpendingType: "wants",
	})
	if err != nil {
		t.Fatalf("create rule: %v", err)
	}
	if rule.Pattern != "coffee" || rule.SpendingType != "wants" {
		t.Fatalf("unexpected rule: %+v", rule)
	}

	if _, err := service.Create(ctx, testUserA, CreateInput{
		Pattern:      "bad",
		Category:     "Food",
		SpendingType: "unknown",
	}); !errors.Is(err, ErrValidation) {
		t.Fatalf("invalid spending type error = %v, want ErrValidation", err)
	}

	patched, err := service.Patch(ctx, testUserA, rule.ID, PatchInput{
		Category:     ptr("Drinks"),
		SpendingType: ptr("impulsive"),
	})
	if err != nil {
		t.Fatalf("patch rule: %v", err)
	}
	if patched.Category != "Drinks" || patched.SpendingType != "impulsive" {
		t.Fatalf("unexpected patched rule: %+v", patched)
	}
	if patched.Revision != rule.Revision+1 {
		t.Fatalf("revision = %d, want %d", patched.Revision, rule.Revision+1)
	}

	items, err := service.List(ctx, testUserA)
	if err != nil {
		t.Fatalf("list rules: %v", err)
	}
	if len(items) != 1 {
		t.Fatalf("list length = %d, want 1", len(items))
	}

	if _, err := service.Get(ctx, testUserB, rule.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user get error = %v, want ErrNotFound", err)
	}
	if _, err := service.Patch(ctx, testUserB, rule.ID, PatchInput{Category: ptr("Stolen")}); !errors.Is(err, ErrNotFound) {
		t.Fatalf("cross-user patch error = %v, want ErrNotFound", err)
	}

	if err := service.Delete(ctx, testUserA, rule.ID); err != nil {
		t.Fatalf("delete rule: %v", err)
	}
	if _, err := service.Get(ctx, testUserA, rule.ID); !errors.Is(err, ErrNotFound) {
		t.Fatalf("get deleted rule error = %v, want ErrNotFound", err)
	}
}

func ptr(value string) *string {
	return &value
}
