package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"strings"
	"time"
	"unicode/utf8"

	aisvc "github.com/andrew/fintrack/server/internal/ai"
)

const (
	aiHealthTimeout   = 10 * time.Second
	aiSnapshotTimeout = 15 * time.Second
)

// AIHealthService is implemented by *ai.Client and by test doubles.
type AIHealthService interface {
	Health(ctx context.Context) (aisvc.HealthStatus, error)
}

// AISnapshotService is implemented by *ai.Metrics and by test doubles.
type AISnapshotService interface {
	BuildSnapshot(ctx context.Context, userID string, input aisvc.PeriodInput) (aisvc.Snapshot, error)
}

// AIChatService is implemented by *ai.ChatService and by test doubles.
type AIChatService interface {
	Chat(ctx context.Context, userID, message, period string) (aisvc.ChatResult, error)
	Analysis(ctx context.Context, userID, period string) (aisvc.AnalysisResult, error)
	Timeout() time.Duration
	AnalysisTimeout() time.Duration
}

// AIHandler exposes Ollama health information, deterministic snapshots and chat.
type AIHandler struct {
	service   AIHealthService
	snapshots AISnapshotService
	chat      AIChatService
	enabled   bool
	logger    *slog.Logger
}

type aiHealthResponse struct {
	Available bool   `json:"available"`
	Model     string `json:"model"`
	Loaded    bool   `json:"loaded"`
	LatencyMS int64  `json:"latency_ms"`
}

func NewAIHandler(service AIHealthService, snapshots AISnapshotService,
	chat AIChatService, enabled bool, logger *slog.Logger) *AIHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &AIHandler{
		service:   service,
		snapshots: snapshots,
		chat:      chat,
		enabled:   enabled,
		logger:    logger,
	}
}

// Health reports whether Ollama is reachable and the configured model is
// installed and loaded.
func (h *AIHandler) Health(w http.ResponseWriter, r *http.Request) {
	if !h.enabled {
		writeError(w, http.StatusNotFound, "ai_disabled")
		return
	}
	if h.service == nil {
		writeError(w, http.StatusServiceUnavailable, "ai_unavailable")
		return
	}

	ctx, cancel := context.WithTimeout(r.Context(), aiHealthTimeout)
	defer cancel()

	start := time.Now()
	status, err := h.service.Health(ctx)
	latency := time.Since(start).Milliseconds()
	if err != nil || !status.Available {
		h.logger.Warn("ai health check failed",
			"latency_ms", latency,
			"error", err,
		)
		writeError(w, http.StatusServiceUnavailable, "ai_unavailable")
		return
	}

	h.logger.Info("ai health check",
		"model", status.Model,
		"loaded", status.Loaded,
		"latency_ms", latency,
	)

	writeJSON(w, http.StatusOK, aiHealthResponse{
		Available: true,
		Model:     status.Model,
		Loaded:    status.Loaded,
		LatencyMS: latency,
	})
}

// Snapshot returns the deterministic financial context for a period.
func (h *AIHandler) Snapshot(w http.ResponseWriter, r *http.Request) {
	if !h.enabled {
		writeError(w, http.StatusNotFound, "ai_disabled")
		return
	}
	if h.snapshots == nil {
		writeError(w, http.StatusServiceUnavailable, "ai_unavailable")
		return
	}

	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeError(w, http.StatusUnauthorized, "unauthorized")
		return
	}

	period := r.URL.Query().Get("period")
	if period == "" {
		period = "this_month"
	}
	input := aisvc.PeriodInput{
		Type: period,
		From: r.URL.Query().Get("from"),
		To:   r.URL.Query().Get("to"),
	}

	ctx, cancel := context.WithTimeout(r.Context(), aiSnapshotTimeout)
	defer cancel()

	start := time.Now()
	snapshot, err := h.snapshots.BuildSnapshot(ctx, identity.UserID, input)
	latency := time.Since(start).Milliseconds()
	if err != nil {
		if errors.Is(err, aisvc.ErrInvalidPeriod) {
			writeError(w, http.StatusBadRequest, "invalid_period")
			return
		}
		h.logger.Warn("ai snapshot failed",
			"period", period,
			"latency_ms", latency,
			"error", err,
		)
		writeError(w, http.StatusInternalServerError, "snapshot_failed")
		return
	}

	h.logger.Info("ai snapshot",
		"period", snapshot.Period.Type,
		"days", snapshot.Period.Days,
		"categories", len(snapshot.Categories),
		"latency_ms", latency,
	)

	writeJSON(w, http.StatusOK, snapshot)
}

// Chat builds a snapshot and asks the local model to phrase it. If Ollama is
// unavailable the service returns a deterministic fallback answer.
func (h *AIHandler) Chat(w http.ResponseWriter, r *http.Request) {
	if !h.enabled {
		writeError(w, http.StatusNotFound, "ai_disabled")
		return
	}
	if h.chat == nil {
		writeError(w, http.StatusServiceUnavailable, "ai_unavailable")
		return
	}

	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeError(w, http.StatusUnauthorized, "unauthorized")
		return
	}

	controller := http.NewResponseController(w)
	if err := controller.SetWriteDeadline(time.Now().Add(h.chat.Timeout() + 30*time.Second)); err != nil {
		h.logger.Debug("ai chat write deadline is not supported", "error", err)
	}

	r.Body = http.MaxBytesReader(w, r.Body, 16*1024)
	var request struct {
		Message string `json:"message"`
		Period  string `json:"period"`
	}
	if err := json.NewDecoder(r.Body).Decode(&request); err != nil {
		writeError(w, http.StatusBadRequest, "bad_request")
		return
	}

	message := strings.TrimSpace(request.Message)
	period := strings.TrimSpace(request.Period)
	if period == "" {
		period = "this_month"
	}
	if message == "" || utf8.RuneCountInString(message) > aisvc.MaxChatMessageRunes ||
		!aisvc.IsValidChatPeriod(period) {
		writeError(w, http.StatusBadRequest, "bad_request")
		return
	}

	ctx, cancel := context.WithTimeout(r.Context(), h.chat.Timeout())
	defer cancel()

	start := time.Now()
	result, err := h.chat.Chat(ctx, identity.UserID, message, period)
	if err != nil {
		h.writeAIError(w, err, period, start)
		return
	}

	h.logger.Info("ai chat",
		"period", result.Period,
		"fallback", result.Fallback,
		"latency_ms", result.LatencyMS,
	)
	writeJSON(w, http.StatusOK, result)
}

// Analysis builds a full report for the one-click analysis endpoint.
func (h *AIHandler) Analysis(w http.ResponseWriter, r *http.Request) {
	if !h.enabled {
		writeError(w, http.StatusNotFound, "ai_disabled")
		return
	}
	if h.chat == nil {
		writeError(w, http.StatusServiceUnavailable, "ai_unavailable")
		return
	}

	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeError(w, http.StatusUnauthorized, "unauthorized")
		return
	}

	controller := http.NewResponseController(w)
	if err := controller.SetWriteDeadline(time.Now().Add(h.chat.AnalysisTimeout() + 30*time.Second)); err != nil {
		h.logger.Debug("ai analysis write deadline is not supported", "error", err)
	}

	r.Body = http.MaxBytesReader(w, r.Body, 16*1024)
	var request struct {
		Period string `json:"period"`
	}
	if err := json.NewDecoder(r.Body).Decode(&request); err != nil && !errors.Is(err, io.EOF) {
		writeError(w, http.StatusBadRequest, "bad_request")
		return
	}

	period := strings.TrimSpace(request.Period)
	if period == "" {
		period = "last_3_months"
	}
	if !aisvc.IsValidChatPeriod(period) {
		writeError(w, http.StatusBadRequest, "bad_request")
		return
	}

	ctx, cancel := context.WithTimeout(r.Context(), h.chat.AnalysisTimeout())
	defer cancel()

	start := time.Now()
	result, err := h.chat.Analysis(ctx, identity.UserID, period)
	if err != nil {
		h.writeAIError(w, err, period, start)
		return
	}

	h.logger.Info("ai analysis",
		"period", result.Period,
		"fallback", result.Fallback,
		"latency_ms", result.LatencyMS,
	)
	writeJSON(w, http.StatusOK, result)
}

func (h *AIHandler) writeAIError(w http.ResponseWriter, err error, period string, start time.Time) {
	switch {
	case errors.Is(err, aisvc.ErrInvalidMessage), errors.Is(err, aisvc.ErrInvalidPeriod):
		writeError(w, http.StatusBadRequest, "bad_request")
	case errors.Is(err, aisvc.ErrBusy):
		writeError(w, http.StatusTooManyRequests, "ai_busy")
	case errors.Is(err, aisvc.ErrTimeout), errors.Is(err, context.DeadlineExceeded):
		writeError(w, http.StatusGatewayTimeout, "ai_timeout")
	case errors.Is(err, aisvc.ErrUnavailable):
		writeError(w, http.StatusServiceUnavailable, "ai_unavailable")
	default:
		h.logger.Warn("ai request failed",
			"period", period,
			"latency_ms", time.Since(start).Milliseconds(),
			"error", err,
		)
		writeError(w, http.StatusServiceUnavailable, "ai_unavailable")
	}
}
