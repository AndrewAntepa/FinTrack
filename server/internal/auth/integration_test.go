package auth

import (
	"context"
	"errors"
	"io"
	"log/slog"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/db"
)

func TestAuthServiceIntegration(t *testing.T) {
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

	logger := slog.New(slog.NewTextHandler(io.Discard, nil))
	service := NewService(database.Pool(), 10*time.Minute, logger)

	var createdCodes []string
	var createdDevices []string
	t.Cleanup(func() {
		cleanupCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()

		for _, code := range createdCodes {
			_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM pairing_codes WHERE code = $1`, code)
		}
		for _, deviceID := range createdDevices {
			_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM audit_log WHERE details->>'device_id' = $1`, deviceID)
			_, _ = database.Pool().Exec(cleanupCtx, `DELETE FROM devices WHERE id = $1::uuid`, deviceID)
		}
	})

	pairingCode, err := service.CreatePairingCode(ctx, "integration-test", "pc")
	if err != nil {
		t.Fatalf("create pairing code: %v", err)
	}
	createdCodes = append(createdCodes, pairingCode.Code)

	result, err := service.Pair(ctx, pairingCode.Code, "integration-test", "pc")
	if err != nil {
		t.Fatalf("pair: %v", err)
	}
	createdDevices = append(createdDevices, result.DeviceID)

	if result.UserID != singleUserID {
		t.Fatalf("user id = %q, want %q", result.UserID, singleUserID)
	}
	if result.Token == "" {
		t.Fatal("pair returned empty token")
	}

	identity, err := service.Authenticate(ctx, result.Token)
	if err != nil {
		t.Fatalf("authenticate: %v", err)
	}
	if identity.DeviceID != result.DeviceID || identity.DeviceName != "integration-test" || identity.Platform != "pc" {
		t.Fatalf("unexpected identity: %+v", identity)
	}

	if _, err := service.Pair(ctx, pairingCode.Code, "reuse-test", "pc"); !errors.Is(err, ErrInvalidPairingCode) {
		t.Fatalf("second pair error = %v, want ErrInvalidPairingCode", err)
	}

	if err := service.Logout(ctx, result.DeviceID); err != nil {
		t.Fatalf("logout: %v", err)
	}
	if _, err := service.Authenticate(ctx, result.Token); !errors.Is(err, ErrUnauthorized) {
		t.Fatalf("authenticate after logout error = %v, want ErrUnauthorized", err)
	}

	expiredCode, err := service.CreatePairingCode(ctx, "expired-test", "pc")
	if err != nil {
		t.Fatalf("create expired pairing code: %v", err)
	}
	createdCodes = append(createdCodes, expiredCode.Code)

	if _, err := database.Pool().Exec(ctx, `
		UPDATE pairing_codes
		SET expires_at = now() - interval '1 minute'
		WHERE code = $1
	`, expiredCode.Code); err != nil {
		t.Fatalf("expire pairing code: %v", err)
	}

	if _, err := service.Pair(ctx, expiredCode.Code, "expired-test", "pc"); !errors.Is(err, ErrInvalidPairingCode) {
		t.Fatalf("expired pair error = %v, want ErrInvalidPairingCode", err)
	}

	if _, err := service.Pair(ctx, "NOPE2345", "invalid-test", "pc"); !errors.Is(err, ErrInvalidPairingCode) {
		t.Fatalf("invalid pair error = %v, want ErrInvalidPairingCode", err)
	}

	if _, err := service.Authenticate(ctx, "not-a-token"); !errors.Is(err, ErrUnauthorized) {
		t.Fatalf("invalid token error = %v, want ErrUnauthorized", err)
	}
}
