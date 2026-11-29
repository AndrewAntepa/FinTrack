package httpapi

import (
	"context"
	"log/slog"
	"net/http"
	"time"
)

// Pinger is implemented by *db.DB and by test doubles.
type Pinger interface {
	Ping(ctx context.Context) error
}

// HealthHandler serves liveness and readiness endpoints.
type HealthHandler struct {
	database Pinger
	logger   *slog.Logger
	timeout  time.Duration
}

type healthResponse struct {
	Status string `json:"status"`
	Reason string `json:"reason,omitempty"`
}

func NewHealthHandler(database Pinger, logger *slog.Logger, timeout time.Duration) *HealthHandler {
	if logger == nil {
		logger = slog.Default()
	}
	if timeout <= 0 {
		timeout = 3 * time.Second
	}
	return &HealthHandler{
		database: database,
		logger:   logger,
		timeout:  timeout,
	}
}

// Healthz is liveness: it never checks the database and always returns 200.
func (h *HealthHandler) Healthz(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, healthResponse{Status: "ok"})
}

// Readyz is readiness: it checks the database and returns 503 when unavailable.
func (h *HealthHandler) Readyz(w http.ResponseWriter, r *http.Request) {
	if h.database == nil {
		writeJSON(w, http.StatusServiceUnavailable, healthResponse{
			Status: "unavailable",
			Reason: "database unavailable",
		})
		return
	}

	ctx, cancel := context.WithTimeout(r.Context(), h.timeout)
	defer cancel()

	if err := h.database.Ping(ctx); err != nil {
		h.logger.Warn("readiness check failed", "error", err)
		writeJSON(w, http.StatusServiceUnavailable, healthResponse{
			Status: "unavailable",
			Reason: "database unavailable",
		})
		return
	}

	writeJSON(w, http.StatusOK, healthResponse{Status: "ok"})
}
