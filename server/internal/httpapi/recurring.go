package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/recurring"
	"github.com/go-chi/chi/v5"
)

// RecurringService is the subset of recurring.Service used by HTTP handlers.
type RecurringService interface {
	List(ctx context.Context, userID, activeFilter string) ([]recurring.RecurringTx, error)
	Get(ctx context.Context, userID, recurringID string) (recurring.RecurringTx, error)
	Create(ctx context.Context, userID string, input recurring.CreateInput) (recurring.RecurringTx, error)
	Patch(ctx context.Context, userID, recurringID string, input recurring.PatchInput) (recurring.RecurringTx, error)
	Delete(ctx context.Context, userID, recurringID string) error
}

type RecurringHandler struct {
	service RecurringService
	logger  *slog.Logger
}

func NewRecurringHandler(service RecurringService, logger *slog.Logger) *RecurringHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &RecurringHandler{service: service, logger: logger}
}

type createRecurringRequest struct {
	Type         string  `json:"type"`
	AmountMinor  int64   `json:"amount_minor"`
	Category     string  `json:"category"`
	AccountID    string  `json:"account_id"`
	Frequency    string  `json:"frequency"`
	StartOn      string  `json:"start_on"`
	EndOn        *string `json:"end_on"`
	Note         *string `json:"note"`
	SpendingType *string `json:"spending_type"`
}

type patchRecurringRequest struct {
	AmountMinor  *int64  `json:"amount_minor"`
	Category     *string `json:"category"`
	AccountID    *string `json:"account_id"`
	Frequency    *string `json:"frequency"`
	StartOn      *string `json:"start_on"`
	EndOn        *string `json:"end_on"`
	IsActive     *bool   `json:"is_active"`
	Note         *string `json:"note"`
	SpendingType *string `json:"spending_type"`
}

type recurringResponse struct {
	Items []recurring.RecurringTx `json:"items"`
}

type recurringErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *RecurringHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeRecurringError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID, r.URL.Query().Get("is_active"))
	if err != nil {
		h.writeServiceError(w, err, "list recurring transactions failed")
		return
	}
	if items == nil {
		items = make([]recurring.RecurringTx, 0)
	}

	writeJSON(w, http.StatusOK, recurringResponse{Items: items})
}

func (h *RecurringHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeRecurringError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createRecurringRequest
	if !decodeRecurringJSON(w, r, &request, false) {
		return
	}

	item, err := h.service.Create(r.Context(), identity.UserID, recurring.CreateInput{
		Type:         request.Type,
		AmountMinor:  request.AmountMinor,
		Category:     request.Category,
		AccountID:    request.AccountID,
		Frequency:    request.Frequency,
		StartOn:      request.StartOn,
		EndOn:        request.EndOn,
		Note:         request.Note,
		SpendingType: request.SpendingType,
	})
	if err != nil {
		h.writeServiceError(w, err, "create recurring transaction failed")
		return
	}

	writeJSON(w, http.StatusCreated, item)
}

func (h *RecurringHandler) Get(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeRecurringError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	item, err := h.service.Get(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "get recurring transaction failed")
		return
	}

	writeJSON(w, http.StatusOK, item)
}

func (h *RecurringHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeRecurringError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchRecurringRequest
	if !decodeRecurringJSON(w, r, &request, true) {
		return
	}

	item, err := h.service.Patch(r.Context(), identity.UserID, chi.URLParam(r, "id"), recurring.PatchInput{
		AmountMinor:  request.AmountMinor,
		Category:     request.Category,
		AccountID:    request.AccountID,
		Frequency:    request.Frequency,
		StartOn:      request.StartOn,
		EndOn:        request.EndOn,
		IsActive:     request.IsActive,
		Note:         request.Note,
		SpendingType: request.SpendingType,
	})
	if err != nil {
		h.writeServiceError(w, err, "patch recurring transaction failed")
		return
	}

	writeJSON(w, http.StatusOK, item)
}

func (h *RecurringHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeRecurringError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete recurring transaction failed")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

func (h *RecurringHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, recurring.ErrNotFound):
		writeRecurringError(w, http.StatusNotFound, "not_found", "recurring transaction not found")
	case errors.Is(err, recurring.ErrAccountNotFound):
		writeRecurringError(w, http.StatusNotFound, "account_not_found", "account not found")
	case errors.Is(err, recurring.ErrValidation):
		writeRecurringError(w, http.StatusBadRequest, "validation_error", "invalid recurring transaction payload")
	default:
		h.logger.Error(logMessage, "error", err)
		writeRecurringError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeRecurringJSON(w http.ResponseWriter, r *http.Request, target any, disallowUnknown bool) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if disallowUnknown {
		decoder.DisallowUnknownFields()
	}
	if err := decoder.Decode(target); err != nil {
		writeRecurringError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body or unsupported field")
		return false
	}
	return true
}

func writeRecurringError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, recurringErrorResponse{Error: code, Message: message})
}
