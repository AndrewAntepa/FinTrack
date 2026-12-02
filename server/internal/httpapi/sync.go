package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/andrew/fintrack/server/internal/sync"
)

// SyncService is the subset of sync.Service used by HTTP handlers.
type SyncService interface {
	Pull(ctx context.Context, userID, deviceID string, input sync.PullInput) (sync.PullResult, error)
	Push(ctx context.Context, userID, deviceID string, operations []sync.PushOperation) (sync.PushResult, error)
}

// SyncHandler serves pull-based synchronization.
type SyncHandler struct {
	service SyncService
	logger  *slog.Logger
}

func NewSyncHandler(service SyncService, logger *slog.Logger) *SyncHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &SyncHandler{service: service, logger: logger}
}

type syncErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

const maxSyncPushOperations = 500

// Pull returns changes newer than the supplied cursor.
func (h *SyncHandler) Pull(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeSyncError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	query := r.URL.Query()

	var since time.Time
	if raw := strings.TrimSpace(query.Get("since")); raw != "" {
		parsed, err := time.Parse(time.RFC3339, raw)
		if err != nil {
			writeSyncError(w, http.StatusBadRequest, "invalid_request", "since must be an RFC3339 timestamp")
			return
		}
		since = parsed.UTC()
	}

	limit := 0
	if raw := strings.TrimSpace(query.Get("limit")); raw != "" {
		parsed, err := strconv.Atoi(raw)
		if err != nil || parsed <= 0 {
			writeSyncError(w, http.StatusBadRequest, "invalid_request", "limit must be a positive integer")
			return
		}
		limit = parsed
	}

	result, err := h.service.Pull(r.Context(), identity.UserID, identity.DeviceID, sync.PullInput{
		Since:   since,
		SinceID: strings.TrimSpace(query.Get("since_id")),
		Limit:   limit,
	})
	if err != nil {
		if errors.Is(err, sync.ErrValidation) {
			writeSyncError(w, http.StatusBadRequest, "invalid_request", "invalid pull parameters")
			return
		}
		h.logger.Error("sync pull failed", "error", err)
		writeSyncError(w, http.StatusInternalServerError, "internal_error", "internal server error")
		return
	}

	writeJSON(w, http.StatusOK, result)
}

func writeSyncError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, syncErrorResponse{Error: code, Message: message})
}

// Push applies a batch of client operations.
func (h *SyncHandler) Push(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeSyncError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	r.Body = http.MaxBytesReader(w, r.Body, 4<<20)
	var request sync.PushRequest
	if err := json.NewDecoder(r.Body).Decode(&request); err != nil {
		writeSyncError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body")
		return
	}
	if request.DeviceID != nil {
		deviceID := strings.TrimSpace(*request.DeviceID)
		if deviceID != "" && !strings.EqualFold(deviceID, identity.DeviceID) {
			writeSyncError(w, http.StatusBadRequest, "invalid_request", "device_id does not match the authenticated device")
			return
		}
	}
	if len(request.Operations) > maxSyncPushOperations {
		writeSyncError(w, http.StatusBadRequest, "invalid_request", "too many operations in one batch")
		return
	}

	result, err := h.service.Push(r.Context(), identity.UserID, identity.DeviceID, request.Operations)
	if err != nil {
		if errors.Is(err, sync.ErrValidation) {
			writeSyncError(w, http.StatusBadRequest, "invalid_request", "invalid push payload")
			return
		}
		h.logger.Error("sync push failed", "error", err)
		writeSyncError(w, http.StatusInternalServerError, "internal_error", "internal server error")
		return
	}

	writeJSON(w, http.StatusOK, result)
}
