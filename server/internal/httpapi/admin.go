package httpapi

import (
	"context"
	"log/slog"
	"net/http"
	"time"
)

// RecurringGenerator is the subset of recurring.Generator used by the admin API.
type RecurringGenerator interface {
	RunOnce(ctx context.Context, today time.Time) (generated, skipped int, err error)
}

// AdminHandler exposes maintenance endpoints.
type AdminHandler struct {
	generator RecurringGenerator
	logger    *slog.Logger
}

func NewAdminHandler(generator RecurringGenerator, logger *slog.Logger) *AdminHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &AdminHandler{generator: generator, logger: logger}
}

type runRecurringResponse struct {
	Generated int `json:"generated"`
	Skipped   int `json:"skipped"`
}

// RunRecurring triggers one recurring generation pass for debugging.
func (h *AdminHandler) RunRecurring(w http.ResponseWriter, r *http.Request) {
	if _, ok := IdentityFromContext(r.Context()); !ok {
		writeSyncError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	generated, skipped, err := h.generator.RunOnce(r.Context(), time.Now().UTC())
	if err != nil {
		h.logger.Error("run recurring failed", "error", err)
		writeSyncError(w, http.StatusInternalServerError, "internal_error", "internal server error")
		return
	}

	writeJSON(w, http.StatusOK, runRecurringResponse{Generated: generated, Skipped: skipped})
}
