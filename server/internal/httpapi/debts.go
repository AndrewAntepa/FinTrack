package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/debts"
	"github.com/go-chi/chi/v5"
)

// DebtsService is the subset of debts.Service used by HTTP handlers.
type DebtsService interface {
	List(ctx context.Context, userID, direction string) ([]debts.Debt, error)
	Get(ctx context.Context, userID, debtID string) (debts.Debt, error)
	Create(ctx context.Context, userID string, input debts.CreateInput) (debts.Debt, error)
	Patch(ctx context.Context, userID, debtID string, input debts.PatchInput) (debts.Debt, error)
	Delete(ctx context.Context, userID, debtID string) error
	ListRepayments(ctx context.Context, userID, debtID string) ([]debts.Repayment, error)
	CreateRepayment(ctx context.Context, userID, debtID string, input debts.RepaymentInput) (debts.RepaymentResult, bool, error)
}

type DebtsHandler struct {
	service DebtsService
	logger  *slog.Logger
}

func NewDebtsHandler(service DebtsService, logger *slog.Logger) *DebtsHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &DebtsHandler{service: service, logger: logger}
}

type createDebtRequest struct {
	Counterparty        string  `json:"counterparty"`
	Direction           string  `json:"direction"`
	OriginalAmountMinor int64   `json:"original_amount_minor"`
	Description         *string `json:"description"`
	DueOn               *string `json:"due_on"`
}

type patchDebtRequest struct {
	Counterparty *string `json:"counterparty"`
	Description  *string `json:"description"`
	DueOn        *string `json:"due_on"`
}

type repaymentRequest struct {
	AccountID   string  `json:"account_id"`
	AmountMinor int64   `json:"amount_minor"`
	OccurredOn  string  `json:"occurred_on"`
	Note        *string `json:"note"`
	OperationID string  `json:"operation_id"`
}

type debtsResponse struct {
	Items []debts.Debt `json:"items"`
}

type repaymentsResponse struct {
	Items []debts.Repayment `json:"items"`
}

type debtsErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *DebtsHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeDebtsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID, r.URL.Query().Get("direction"))
	if err != nil {
		h.writeServiceError(w, err, "list debts failed")
		return
	}
	if items == nil {
		items = make([]debts.Debt, 0)
	}

	writeJSON(w, http.StatusOK, debtsResponse{Items: items})
}

func (h *DebtsHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeDebtsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createDebtRequest
	if !decodeDebtsJSON(w, r, &request, false) {
		return
	}

	debt, err := h.service.Create(r.Context(), identity.UserID, debts.CreateInput{
		Counterparty:        request.Counterparty,
		Direction:           request.Direction,
		OriginalAmountMinor: request.OriginalAmountMinor,
		Description:         request.Description,
		DueOn:               request.DueOn,
	})
	if err != nil {
		h.writeServiceError(w, err, "create debt failed")
		return
	}

	writeJSON(w, http.StatusCreated, debt)
}

func (h *DebtsHandler) Get(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeDebtsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	debt, err := h.service.Get(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "get debt failed")
		return
	}

	writeJSON(w, http.StatusOK, debt)
}

func (h *DebtsHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeDebtsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchDebtRequest
	if !decodeDebtsJSON(w, r, &request, true) {
		return
	}

	debt, err := h.service.Patch(r.Context(), identity.UserID, chi.URLParam(r, "id"), debts.PatchInput{
		Counterparty: request.Counterparty,
		Description:  request.Description,
		DueOn:        request.DueOn,
	})
	if err != nil {
		h.writeServiceError(w, err, "patch debt failed")
		return
	}

	writeJSON(w, http.StatusOK, debt)
}

func (h *DebtsHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeDebtsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete debt failed")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

func (h *DebtsHandler) ListRepayments(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeDebtsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.ListRepayments(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "list debt repayments failed")
		return
	}
	if items == nil {
		items = make([]debts.Repayment, 0)
	}

	writeJSON(w, http.StatusOK, repaymentsResponse{Items: items})
}

func (h *DebtsHandler) CreateRepayment(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeDebtsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request repaymentRequest
	if !decodeDebtsJSON(w, r, &request, false) {
		return
	}

	result, created, err := h.service.CreateRepayment(r.Context(), identity.UserID, chi.URLParam(r, "id"), debts.RepaymentInput{
		AccountID:   request.AccountID,
		AmountMinor: request.AmountMinor,
		OccurredOn:  request.OccurredOn,
		Note:        request.Note,
		OperationID: request.OperationID,
	})
	if err != nil {
		h.writeServiceError(w, err, "create debt repayment failed")
		return
	}

	status := http.StatusOK
	if created {
		status = http.StatusCreated
	}
	writeJSON(w, status, result)
}

func (h *DebtsHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, debts.ErrNotFound):
		writeDebtsError(w, http.StatusNotFound, "not_found", "debt not found")
	case errors.Is(err, debts.ErrAccountNotFound):
		writeDebtsError(w, http.StatusNotFound, "account_not_found", "account not found")
	case errors.Is(err, debts.ErrValidation):
		writeDebtsError(w, http.StatusBadRequest, "validation_error", "invalid debt payload")
	case errors.Is(err, debts.ErrOverpayment):
		writeDebtsError(w, http.StatusBadRequest, "overpayment", "repayment exceeds the remaining amount")
	case errors.Is(err, debts.ErrHasRepayments):
		writeDebtsError(w, http.StatusBadRequest, "has_repayments", "cannot delete a debt with repayments")
	case errors.Is(err, debts.ErrOperationConflict):
		writeDebtsError(w, http.StatusConflict, "operation_conflict", "operation_id is already used")
	default:
		h.logger.Error(logMessage, "error", err)
		writeDebtsError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeDebtsJSON(w http.ResponseWriter, r *http.Request, target any, disallowUnknown bool) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if disallowUnknown {
		decoder.DisallowUnknownFields()
	}
	if err := decoder.Decode(target); err != nil {
		writeDebtsError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body or unsupported field")
		return false
	}
	return true
}

func writeDebtsError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, debtsErrorResponse{Error: code, Message: message})
}
