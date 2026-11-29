package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/accounts"
	"github.com/go-chi/chi/v5"
)

// AccountsService is the subset of accounts.Service used by HTTP handlers.
type AccountsService interface {
	List(ctx context.Context, userID string) ([]accounts.Account, error)
	Get(ctx context.Context, userID, accountID string) (accounts.Account, error)
	Create(ctx context.Context, userID string, input accounts.CreateInput) (accounts.Account, error)
	Patch(ctx context.Context, userID, accountID string, input accounts.PatchInput) (accounts.Account, error)
	Delete(ctx context.Context, userID, accountID string) error
	ListAdjustments(ctx context.Context, userID, accountID string) ([]accounts.Adjustment, error)
	CreateAdjustment(ctx context.Context, userID, accountID string, input accounts.AdjustmentInput) (accounts.Adjustment, bool, error)
}

type AccountsHandler struct {
	service AccountsService
	logger  *slog.Logger
}

func NewAccountsHandler(service AccountsService, logger *slog.Logger) *AccountsHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &AccountsHandler{service: service, logger: logger}
}

type createAccountRequest struct {
	Name                string          `json:"name"`
	Type                string          `json:"type"`
	Description         *string         `json:"description"`
	Color               *string         `json:"color"`
	SortOrder           *int32          `json:"sort_order"`
	CreditLimitMinor    *int64          `json:"credit_limit_minor"`
	InitialBalanceMinor *int64          `json:"initial_balance_minor"`
	BalanceMinor        json.RawMessage `json:"balance_minor"`
}

type patchAccountRequest struct {
	Name             *string         `json:"name"`
	Description      *string         `json:"description"`
	Color            *string         `json:"color"`
	SortOrder        *int32          `json:"sort_order"`
	CreditLimitMinor *int64          `json:"credit_limit_minor"`
	BalanceMinor     json.RawMessage `json:"balance_minor"`
}

type adjustmentRequest struct {
	AmountMinor int64  `json:"amount_minor"`
	Reason      string `json:"reason"`
	OperationID string `json:"operation_id"`
}

type accountsResponse struct {
	Items []accounts.Account `json:"items"`
}

type adjustmentsResponse struct {
	Items []accounts.Adjustment `json:"items"`
}

type accountsErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *AccountsHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeAccountsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID)
	if err != nil {
		h.internalError(w, "list accounts failed", err)
		return
	}
	if items == nil {
		items = make([]accounts.Account, 0)
	}

	writeJSON(w, http.StatusOK, accountsResponse{Items: items})
}

func (h *AccountsHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeAccountsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createAccountRequest
	if !decodeAccountsJSON(w, r, &request) {
		return
	}
	if len(request.BalanceMinor) > 0 {
		writeAccountsError(w, http.StatusBadRequest, "balance_readonly", "balance_minor is read-only; use adjustments")
		return
	}

	sortOrder := int32(0)
	if request.SortOrder != nil {
		sortOrder = *request.SortOrder
	}
	initialBalance := int64(0)
	if request.InitialBalanceMinor != nil {
		initialBalance = *request.InitialBalanceMinor
	}

	account, err := h.service.Create(r.Context(), identity.UserID, accounts.CreateInput{
		Name:                request.Name,
		Type:                request.Type,
		Description:         request.Description,
		Color:               request.Color,
		SortOrder:           sortOrder,
		CreditLimitMinor:    request.CreditLimitMinor,
		InitialBalanceMinor: initialBalance,
	})
	if err != nil {
		h.writeServiceError(w, err, "create account failed")
		return
	}

	writeJSON(w, http.StatusCreated, account)
}

func (h *AccountsHandler) Get(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeAccountsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	account, err := h.service.Get(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "get account failed")
		return
	}

	writeJSON(w, http.StatusOK, account)
}

func (h *AccountsHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeAccountsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchAccountRequest
	if !decodeAccountsJSON(w, r, &request) {
		return
	}
	if len(request.BalanceMinor) > 0 {
		writeAccountsError(w, http.StatusBadRequest, "balance_readonly", "balance_minor is read-only; use adjustments")
		return
	}

	account, err := h.service.Patch(r.Context(), identity.UserID, chi.URLParam(r, "id"), accounts.PatchInput{
		Name:             request.Name,
		Description:      request.Description,
		Color:            request.Color,
		SortOrder:        request.SortOrder,
		CreditLimitMinor: request.CreditLimitMinor,
	})
	if err != nil {
		h.writeServiceError(w, err, "patch account failed")
		return
	}

	writeJSON(w, http.StatusOK, account)
}

func (h *AccountsHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeAccountsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete account failed")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

func (h *AccountsHandler) ListAdjustments(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeAccountsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.ListAdjustments(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "list adjustments failed")
		return
	}
	if items == nil {
		items = make([]accounts.Adjustment, 0)
	}

	writeJSON(w, http.StatusOK, adjustmentsResponse{Items: items})
}

func (h *AccountsHandler) CreateAdjustment(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeAccountsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request adjustmentRequest
	if !decodeAccountsJSON(w, r, &request) {
		return
	}

	adjustment, created, err := h.service.CreateAdjustment(r.Context(), identity.UserID, chi.URLParam(r, "id"), accounts.AdjustmentInput{
		AmountMinor: request.AmountMinor,
		Reason:      request.Reason,
		OperationID: request.OperationID,
	})
	if err != nil {
		h.writeServiceError(w, err, "create adjustment failed")
		return
	}

	status := http.StatusOK
	if created {
		status = http.StatusCreated
	}
	writeJSON(w, status, adjustment)
}

func (h *AccountsHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, accounts.ErrNotFound):
		writeAccountsError(w, http.StatusNotFound, "not_found", "account not found")
	case errors.Is(err, accounts.ErrLastAccount):
		writeAccountsError(w, http.StatusBadRequest, "last_account", "cannot delete the last active account")
	case errors.Is(err, accounts.ErrValidation):
		writeAccountsError(w, http.StatusBadRequest, "validation_error", "invalid account payload")
	case errors.Is(err, accounts.ErrOperationConflict):
		writeAccountsError(w, http.StatusConflict, "operation_conflict", "operation_id is already used by another account")
	default:
		h.internalError(w, logMessage, err)
	}
}

func (h *AccountsHandler) internalError(w http.ResponseWriter, message string, err error) {
	h.logger.Error(message, "error", err)
	writeAccountsError(w, http.StatusInternalServerError, "internal_error", "internal server error")
}

func decodeAccountsJSON(w http.ResponseWriter, r *http.Request, target any) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	if err := json.NewDecoder(r.Body).Decode(target); err != nil {
		writeAccountsError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body")
		return false
	}
	return true
}

func writeAccountsError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, accountsErrorResponse{Error: code, Message: message})
}
