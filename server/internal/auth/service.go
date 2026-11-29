package auth

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"math/big"
	"strings"
	"sync"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"
)

const (
	singleUserID        = "00000000-0000-0000-0000-000000000001"
	pairingCodeAlphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
	pairingCodeLength   = 8
)

var (
	ErrInvalidPairingCode = errors.New("invalid pairing code")
	ErrUnauthorized       = errors.New("unauthorized")
)

// PairResult is returned after a successful pairing.
type PairResult struct {
	DeviceID string
	UserID   string
	Token    string
}

// Identity is the authenticated device/user context.
type Identity struct {
	UserID     string
	DeviceID   string
	DeviceName string
	Platform   string
}

// PairingCode is created via CLI and consumed once by /auth/pair.
type PairingCode struct {
	Code      string
	ExpiresAt time.Time
}

// Service implements pairing, token authentication, and logout.
type Service struct {
	pool   *pgxpool.Pool
	ttl    time.Duration
	logger *slog.Logger

	mu       sync.Mutex
	lastSeen map[string]time.Time
}

func NewService(pool *pgxpool.Pool, ttl time.Duration, logger *slog.Logger) *Service {
	if ttl <= 0 {
		ttl = 10 * time.Minute
	}
	if logger == nil {
		logger = slog.Default()
	}
	return &Service{
		pool:     pool,
		ttl:      ttl,
		logger:   logger,
		lastSeen: make(map[string]time.Time),
	}
}

// ValidPlatform reports whether platform is supported by the devices table.
func ValidPlatform(platform string) bool {
	switch strings.ToLower(strings.TrimSpace(platform)) {
	case "android", "pc", "other":
		return true
	default:
		return false
	}
}

// GenerateCode creates an 8-character pairing code from the approved alphabet.
func GenerateCode() (string, error) {
	var builder strings.Builder
	builder.Grow(pairingCodeLength)

	limit := big.NewInt(int64(len(pairingCodeAlphabet)))
	for i := 0; i < pairingCodeLength; i++ {
		index, err := rand.Int(rand.Reader, limit)
		if err != nil {
			return "", err
		}
		builder.WriteByte(pairingCodeAlphabet[index.Int64()])
	}

	return builder.String(), nil
}

// CreatePairingCode creates a one-time code for the single seeded user.
func (s *Service) CreatePairingCode(ctx context.Context, deviceName, platform string) (PairingCode, error) {
	platform = strings.ToLower(strings.TrimSpace(platform))
	if !ValidPlatform(platform) {
		return PairingCode{}, fmt.Errorf("invalid platform %q", platform)
	}

	expiresAt := time.Now().UTC().Add(s.ttl)

	for attempt := 0; attempt < 5; attempt++ {
		code, err := GenerateCode()
		if err != nil {
			return PairingCode{}, err
		}

		var result PairingCode
		err = s.pool.QueryRow(ctx, `
			INSERT INTO pairing_codes (user_id, code, device_name, platform, expires_at)
			VALUES ($1::uuid, $2, NULLIF($3, ''), NULLIF($4, ''), $5)
			ON CONFLICT (code) DO NOTHING
			RETURNING code, expires_at
		`, singleUserID, code, strings.TrimSpace(deviceName), platform, expiresAt).Scan(
			&result.Code,
			&result.ExpiresAt,
		)
		if errors.Is(err, pgx.ErrNoRows) {
			continue
		}
		if err != nil {
			return PairingCode{}, err
		}

		s.audit(ctx, "pairing_code.created", map[string]any{
			"device_name": strings.TrimSpace(deviceName),
			"platform":    platform,
			"expires_at":  result.ExpiresAt,
		})
		return result, nil
	}

	return PairingCode{}, errors.New("could not generate a unique pairing code")
}

// Pair consumes a pairing code, creates a device, and returns an opaque bearer token.
func (s *Service) Pair(ctx context.Context, code, deviceName, platform string) (PairResult, error) {
	code = strings.TrimSpace(code)
	deviceName = strings.TrimSpace(deviceName)
	platform = strings.ToLower(strings.TrimSpace(platform))

	if code == "" || deviceName == "" || !ValidPlatform(platform) {
		return PairResult{}, ErrInvalidPairingCode
	}

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return PairResult{}, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	var (
		pairingID string
		userID    string
		expiresAt time.Time
		usedAt    pgtype.Timestamptz
	)

	err = tx.QueryRow(ctx, `
		SELECT id::text, user_id::text, expires_at, used_at
		FROM pairing_codes
		WHERE code = $1
		FOR UPDATE
	`, code).Scan(&pairingID, &userID, &expiresAt, &usedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return PairResult{}, ErrInvalidPairingCode
	}
	if err != nil {
		return PairResult{}, err
	}
	if usedAt.Valid || !expiresAt.After(time.Now()) {
		return PairResult{}, ErrInvalidPairingCode
	}

	token, err := generateToken()
	if err != nil {
		return PairResult{}, err
	}
	tokenHash := sha256.Sum256([]byte(token))

	tag, err := tx.Exec(ctx, `
		UPDATE pairing_codes
		SET used_at = now()
		WHERE id = $1::uuid AND used_at IS NULL
	`, pairingID)
	if err != nil {
		return PairResult{}, err
	}
	if tag.RowsAffected() != 1 {
		return PairResult{}, ErrInvalidPairingCode
	}

	var deviceID string
	err = tx.QueryRow(ctx, `
		INSERT INTO devices (user_id, name, platform, token_hash)
		VALUES ($1::uuid, $2, $3, $4)
		RETURNING id::text
	`, userID, deviceName, platform, tokenHash[:]).Scan(&deviceID)
	if err != nil {
		return PairResult{}, err
	}

	if err := tx.Commit(ctx); err != nil {
		return PairResult{}, err
	}

	s.audit(ctx, "device.paired", map[string]any{
		"device_id": deviceID,
		"platform":  platform,
	})

	return PairResult{
		DeviceID: deviceID,
		UserID:   userID,
		Token:    token,
	}, nil
}

// Authenticate resolves a bearer token to an active device identity.
func (s *Service) Authenticate(ctx context.Context, token string) (Identity, error) {
	token = strings.TrimSpace(token)
	if token == "" {
		return Identity{}, ErrUnauthorized
	}

	tokenHash := sha256.Sum256([]byte(token))

	var (
		identity  Identity
		revokedAt pgtype.Timestamptz
	)

	err := s.pool.QueryRow(ctx, `
		SELECT id::text, user_id::text, name, platform, revoked_at
		FROM devices
		WHERE token_hash = $1
	`, tokenHash[:]).Scan(
		&identity.DeviceID,
		&identity.UserID,
		&identity.DeviceName,
		&identity.Platform,
		&revokedAt,
	)
	if errors.Is(err, pgx.ErrNoRows) {
		return Identity{}, ErrUnauthorized
	}
	if err != nil {
		return Identity{}, err
	}
	if revokedAt.Valid {
		return Identity{}, ErrUnauthorized
	}

	if s.shouldUpdateLastSeen(identity.DeviceID, time.Now()) {
		if _, err := s.pool.Exec(ctx, `
			UPDATE devices
			SET last_seen_at = now(), updated_at = now()
			WHERE id = $1::uuid AND revoked_at IS NULL
		`, identity.DeviceID); err != nil {
			s.logger.Warn("failed to update last_seen_at", "device_id", identity.DeviceID, "error", err)
		}
	}

	return identity, nil
}

// Logout revokes the current device.
func (s *Service) Logout(ctx context.Context, deviceID string) error {
	tag, err := s.pool.Exec(ctx, `
		UPDATE devices
		SET revoked_at = now(), updated_at = now()
		WHERE id = $1::uuid AND revoked_at IS NULL
	`, deviceID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return nil
	}

	s.audit(ctx, "device.logout", map[string]any{"device_id": deviceID})
	return nil
}

func (s *Service) shouldUpdateLastSeen(deviceID string, now time.Time) bool {
	s.mu.Lock()
	defer s.mu.Unlock()

	last, exists := s.lastSeen[deviceID]
	if !exists || now.Sub(last) >= time.Minute {
		s.lastSeen[deviceID] = now
		return true
	}
	return false
}

func (s *Service) audit(ctx context.Context, event string, details map[string]any) {
	payload, err := json.Marshal(details)
	if err != nil {
		s.logger.Warn("failed to encode audit log details", "event", event, "error", err)
		return
	}

	if _, err := s.pool.Exec(ctx, `
		INSERT INTO audit_log (event, details)
		VALUES ($1, $2::jsonb)
	`, event, string(payload)); err != nil {
		s.logger.Warn("failed to write audit log", "event", event, "error", err)
	}
}

func generateToken() (string, error) {
	buffer := make([]byte, 32)
	if _, err := rand.Read(buffer); err != nil {
		return "", err
	}
	return base64.RawURLEncoding.EncodeToString(buffer), nil
}
