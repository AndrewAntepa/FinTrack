package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"strings"

	"github.com/andrew/fintrack/server/internal/auth"
)

// AuthService is the subset of auth.Service used by HTTP handlers.
type AuthService interface {
	Pair(ctx context.Context, code, deviceName, platform string) (auth.PairResult, error)
	Authenticate(ctx context.Context, token string) (auth.Identity, error)
	Logout(ctx context.Context, deviceID string) error
}

// AuthHandler serves pairing, identity, and logout endpoints.
type AuthHandler struct {
	service AuthService
	logger  *slog.Logger
}

func NewAuthHandler(service AuthService, logger *slog.Logger) *AuthHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &AuthHandler{service: service, logger: logger}
}

type pairRequest struct {
	Code       string `json:"code"`
	DeviceName string `json:"device_name"`
	Platform   string `json:"platform"`
}

type pairResponse struct {
	DeviceID string `json:"device_id"`
	UserID   string `json:"user_id"`
	Token    string `json:"token"`
}

type meResponse struct {
	UserID     string `json:"user_id"`
	DeviceID   string `json:"device_id"`
	DeviceName string `json:"device_name"`
	Platform   string `json:"platform"`
}

type errorResponse struct {
	Error string `json:"error"`
}

// Pair consumes a CLI-created pairing code and returns an opaque bearer token.
func (h *AuthHandler) Pair(w http.ResponseWriter, r *http.Request) {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)

	var request pairRequest
	decoder := json.NewDecoder(r.Body)
	if err := decoder.Decode(&request); err != nil {
		writeError(w, http.StatusBadRequest, "invalid_request")
		return
	}

	code := strings.TrimSpace(request.Code)
	deviceName := strings.TrimSpace(request.DeviceName)
	platform := strings.ToLower(strings.TrimSpace(request.Platform))

	if code == "" || deviceName == "" || !auth.ValidPlatform(platform) {
		writeError(w, http.StatusBadRequest, "invalid_request")
		return
	}

	result, err := h.service.Pair(r.Context(), code, deviceName, platform)
	if err != nil {
		if errors.Is(err, auth.ErrInvalidPairingCode) {
			writeError(w, http.StatusUnauthorized, "invalid_pairing_code")
			return
		}
		h.logger.Error("pairing failed", "error", err)
		writeError(w, http.StatusInternalServerError, "internal_error")
		return
	}

	writeJSON(w, http.StatusOK, pairResponse{
		DeviceID: result.DeviceID,
		UserID:   result.UserID,
		Token:    result.Token,
	})
}

// Me returns the authenticated device identity.
func (h *AuthHandler) Me(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeError(w, http.StatusUnauthorized, "unauthorized")
		return
	}

	writeJSON(w, http.StatusOK, meResponse{
		UserID:     identity.UserID,
		DeviceID:   identity.DeviceID,
		DeviceName: identity.DeviceName,
		Platform:   identity.Platform,
	})
}

// Logout revokes the current device.
func (h *AuthHandler) Logout(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeError(w, http.StatusUnauthorized, "unauthorized")
		return
	}

	if err := h.service.Logout(r.Context(), identity.DeviceID); err != nil {
		h.logger.Error("logout failed", "device_id", identity.DeviceID, "error", err)
		writeError(w, http.StatusInternalServerError, "internal_error")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

type identityContextKey struct{}

// AuthMiddleware authenticates Bearer tokens and stores the identity in context.
func AuthMiddleware(service AuthService, logger *slog.Logger) func(http.Handler) http.Handler {
	if logger == nil {
		logger = slog.Default()
	}
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			token, ok := bearerToken(r.Header.Get("Authorization"))
			if !ok {
				writeError(w, http.StatusUnauthorized, "unauthorized")
				return
			}

			identity, err := service.Authenticate(r.Context(), token)
			if err != nil {
				if !errors.Is(err, auth.ErrUnauthorized) {
					logger.Warn("authentication failed", "error", err)
				}
				writeError(w, http.StatusUnauthorized, "unauthorized")
				return
			}

			ctx := context.WithValue(r.Context(), identityContextKey{}, identity)
			next.ServeHTTP(w, r.WithContext(ctx))
		})
	}
}

// IdentityFromContext returns the authenticated identity, if present.
func IdentityFromContext(ctx context.Context) (auth.Identity, bool) {
	identity, ok := ctx.Value(identityContextKey{}).(auth.Identity)
	return identity, ok
}

func bearerToken(header string) (string, bool) {
	parts := strings.Fields(header)
	if len(parts) != 2 || !strings.EqualFold(parts[0], "Bearer") {
		return "", false
	}
	token := strings.TrimSpace(parts[1])
	if token == "" {
		return "", false
	}
	return token, true
}

func writeError(w http.ResponseWriter, status int, code string) {
	writeJSON(w, status, errorResponse{Error: code})
}
