package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/budgets"
	"github.com/go-chi/chi/v5"
)

// BudgetsService is the subset of budgets.Service used by HTTP handlers.
type BudgetsService interface {
	List(ctx context.Context, userID string) ([]budgets.Budget, error)
	Get(ctx context.Context, userID, budgetID string) (budgets.Budget, error)
	Create(ctx context.Context, userID string, input budgets.CreateInput) (budgets.Budget, error)
	Patch(ctx context.Context, userID, budgetID string, input budgets.PatchInput) (budgets.Budget, error)
	Delete(ctx context.Context, userID, budgetID string) error
}

type BudgetsHandler struct {
	service BudgetsService
	logger  *slog.Logger
}

func NewBudgetsHandler(service BudgetsService, logger *slog.Logger) *BudgetsHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &BudgetsHandler{service: service, logger: logger}
}

type createBudgetRequest struct {
	Category                string  `json:"category"`
	LimitMinor              int64   `json:"limit_minor"`
	AccountID               *string `json:"account_id"`
	IsActive                *bool   `json:"is_active"`
	WarningThresholdPercent *int32  `json:"warning_threshold_percent"`
}

type patchBudgetRequest struct {
	Category                *string `json:"category"`
	LimitMinor              *int64  `json:"limit_minor"`
	AccountID               *string `json:"account_id"`
	IsActive                *bool   `json:"is_active"`
	WarningThresholdPercent *int32  `json:"warning_threshold_percent"`
}

type budgetsResponse struct {
	Items []budgets.Budget `json:"items"`
}

type budgetsErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *BudgetsHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeBudgetsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID)
	if err != nil {
		h.writeServiceError(w, err, "list budgets failed")
		return
	}
	if items == nil {
		items = make([]budgets.Budget, 0)
	}

	writeJSON(w, http.StatusOK, budgetsResponse{Items: items})
}

func (h *BudgetsHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeBudgetsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createBudgetRequest
	if !decodeBudgetsJSON(w, r, &request, false) {
		return
	}

	budget, err := h.service.Create(r.Context(), identity.UserID, budgets.CreateInput{
		Category:                request.Category,
		LimitMinor:              request.LimitMinor,
		AccountID:               request.AccountID,
		IsActive:                request.IsActive,
		WarningThresholdPercent: request.WarningThresholdPercent,
	})
	if err != nil {
		h.writeServiceError(w, err, "create budget failed")
		return
	}

	writeJSON(w, http.StatusCreated, budget)
}

func (h *BudgetsHandler) Get(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeBudgetsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	budget, err := h.service.Get(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "get budget failed")
		return
	}

	writeJSON(w, http.StatusOK, budget)
}

func (h *BudgetsHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeBudgetsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchBudgetRequest
	if !decodeBudgetsJSON(w, r, &request, true) {
		return
	}

	budget, err := h.service.Patch(r.Context(), identity.UserID, chi.URLParam(r, "id"), budgets.PatchInput{
		Category:                request.Category,
		LimitMinor:              request.LimitMinor,
		AccountID:               request.AccountID,
		IsActive:                request.IsActive,
		WarningThresholdPercent: request.WarningThresholdPercent,
	})
	if err != nil {
		h.writeServiceError(w, err, "patch budget failed")
		return
	}

	writeJSON(w, http.StatusOK, budget)
}

func (h *BudgetsHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeBudgetsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete budget failed")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

func (h *BudgetsHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, budgets.ErrNotFound):
		writeBudgetsError(w, http.StatusNotFound, "not_found", "budget not found")
	case errors.Is(err, budgets.ErrAccountNotFound):
		writeBudgetsError(w, http.StatusNotFound, "account_not_found", "account not found")
	case errors.Is(err, budgets.ErrValidation):
		writeBudgetsError(w, http.StatusBadRequest, "validation_error", "invalid budget payload")
	default:
		h.logger.Error(logMessage, "error", err)
		writeBudgetsError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeBudgetsJSON(w http.ResponseWriter, r *http.Request, target any, disallowUnknown bool) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if disallowUnknown {
		decoder.DisallowUnknownFields()
	}
	if err := decoder.Decode(target); err != nil {
		writeBudgetsError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body or unsupported field")
		return false
	}
	return true
}

func writeBudgetsError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, budgetsErrorResponse{Error: code, Message: message})
}
