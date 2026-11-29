package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
	"strconv"

	"github.com/andrew/fintrack/server/internal/transactions"
	"github.com/go-chi/chi/v5"
)

// TransactionsService is the subset of transactions.Service used by HTTP handlers.
type TransactionsService interface {
	List(ctx context.Context, userID string, filter transactions.ListFilter) ([]transactions.Transaction, error)
	Get(ctx context.Context, userID, transactionID string) (transactions.Transaction, error)
	Create(ctx context.Context, userID string, input transactions.CreateInput) (transactions.Transaction, bool, error)
	Update(ctx context.Context, userID, transactionID string, input transactions.UpdateInput) (transactions.Transaction, error)
	PatchNote(ctx context.Context, userID, transactionID string, note *string) (transactions.Transaction, error)
	Delete(ctx context.Context, userID, transactionID string) error
	Void(ctx context.Context, userID, transactionID, operationID string) (transactions.VoidResult, error)
}

type TransactionsHandler struct {
	service TransactionsService
	logger  *slog.Logger
}

func NewTransactionsHandler(service TransactionsService, logger *slog.Logger) *TransactionsHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &TransactionsHandler{service: service, logger: logger}
}

type createTransactionRequest struct {
	Type         string          `json:"type"`
	AmountMinor  int64           `json:"amount_minor"`
	AccountID    string          `json:"account_id"`
	Category     string          `json:"category"`
	Note         *string         `json:"note"`
	OccurredOn   string          `json:"occurred_on"`
	SpendingType *string         `json:"spending_type"`
	OperationID  string          `json:"operation_id"`
	BalanceMinor json.RawMessage `json:"balance_minor"`
	UserID       json.RawMessage `json:"user_id"`
	Revision     json.RawMessage `json:"revision"`
}

type patchTransactionRequest struct {
	AmountMinor  *int64  `json:"amount_minor"`
	Category     *string `json:"category"`
	AccountID    *string `json:"account_id"`
	OccurredOn   *string `json:"occurred_on"`
	Type         *string `json:"type"`
	Note         *string `json:"note"`
	SpendingType *string `json:"spending_type"`
	BaseRevision *int64  `json:"base_revision"`
}

type voidTransactionRequest struct {
	OperationID string `json:"operation_id"`
}

type transactionsResponse struct {
	Items []transactions.Transaction `json:"items"`
}

type voidTransactionResponse struct {
	Original transactions.Transaction `json:"original"`
	Reversal transactions.Transaction `json:"reversal"`
}

type transactionsErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *TransactionsHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeTransactionsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	limit, ok := parseNonNegativeInt(r.URL.Query().Get("limit"), 0)
	if !ok {
		writeTransactionsError(w, http.StatusBadRequest, "validation_error", "limit must be a non-negative integer")
		return
	}
	offset, ok := parseNonNegativeInt(r.URL.Query().Get("offset"), 0)
	if !ok {
		writeTransactionsError(w, http.StatusBadRequest, "validation_error", "offset must be a non-negative integer")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID, transactions.ListFilter{
		From:      r.URL.Query().Get("from"),
		To:        r.URL.Query().Get("to"),
		AccountID: r.URL.Query().Get("account_id"),
		Type:      r.URL.Query().Get("type"),
		Limit:     limit,
		Offset:    offset,
	})
	if err != nil {
		h.writeServiceError(w, err, "list transactions failed")
		return
	}
	if items == nil {
		items = make([]transactions.Transaction, 0)
	}

	writeJSON(w, http.StatusOK, transactionsResponse{Items: items})
}

func (h *TransactionsHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeTransactionsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createTransactionRequest
	if !decodeTransactionsJSON(w, r, &request, false) {
		return
	}
	if len(request.BalanceMinor) > 0 || len(request.UserID) > 0 || len(request.Revision) > 0 {
		writeTransactionsError(w, http.StatusBadRequest, "readonly_field", "balance_minor, user_id and revision are server-managed")
		return
	}

	transaction, created, err := h.service.Create(r.Context(), identity.UserID, transactions.CreateInput{
		Type:         request.Type,
		AmountMinor:  request.AmountMinor,
		AccountID:    request.AccountID,
		Category:     request.Category,
		Note:         request.Note,
		OccurredOn:   request.OccurredOn,
		SpendingType: request.SpendingType,
		OperationID:  request.OperationID,
	})
	if err != nil {
		h.writeServiceError(w, err, "create transaction failed")
		return
	}

	status := http.StatusOK
	if created {
		status = http.StatusCreated
	}
	writeJSON(w, status, transaction)
}

func (h *TransactionsHandler) Get(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeTransactionsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	transaction, err := h.service.Get(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "get transaction failed")
		return
	}

	writeJSON(w, http.StatusOK, transaction)
}

func (h *TransactionsHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeTransactionsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchTransactionRequest
	if !decodeTransactionsJSON(w, r, &request, true) {
		return
	}

	transaction, err := h.service.Update(r.Context(), identity.UserID, chi.URLParam(r, "id"),
		transactions.UpdateInput{
			AmountMinor:  request.AmountMinor,
			Category:     request.Category,
			AccountID:    request.AccountID,
			OccurredOn:   request.OccurredOn,
			Type:         request.Type,
			Note:         request.Note,
			SpendingType: request.SpendingType,
			BaseRevision: request.BaseRevision,
		})
	if err != nil {
		h.writeServiceError(w, err, "patch transaction failed")
		return
	}

	writeJSON(w, http.StatusOK, transaction)
}

func (h *TransactionsHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeTransactionsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete transaction failed")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

func (h *TransactionsHandler) Void(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeTransactionsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request voidTransactionRequest
	if !decodeTransactionsJSON(w, r, &request, false) {
		return
	}

	result, err := h.service.Void(r.Context(), identity.UserID, chi.URLParam(r, "id"), request.OperationID)
	if err != nil {
		h.writeServiceError(w, err, "void transaction failed")
		return
	}

	status := http.StatusOK
	if result.WasCreated {
		status = http.StatusCreated
	}
	writeJSON(w, status, voidTransactionResponse{
		Original: result.Original,
		Reversal: result.Reversal,
	})
}

func (h *TransactionsHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, transactions.ErrNotFound):
		writeTransactionsError(w, http.StatusNotFound, "not_found", "transaction not found")
	case errors.Is(err, transactions.ErrAccountNotFound):
		writeTransactionsError(w, http.StatusNotFound, "account_not_found", "account not found")
	case errors.Is(err, transactions.ErrUnsupportedType):
		writeTransactionsError(w, http.StatusBadRequest, "unsupported_type", "only expense and income are supported")
	case errors.Is(err, transactions.ErrValidation):
		writeTransactionsError(w, http.StatusBadRequest, "validation_error", "invalid transaction payload")
	case errors.Is(err, transactions.ErrOperationConflict):
		writeTransactionsError(w, http.StatusConflict, "operation_conflict", "operation_id is already used")
	case errors.Is(err, transactions.ErrRevisionConflict):
		writeTransactionsError(w, http.StatusConflict, "revision_conflict", "transaction revision mismatch")
	default:
		h.logger.Error(logMessage, "error", err)
		writeTransactionsError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeTransactionsJSON(w http.ResponseWriter, r *http.Request, target any, disallowUnknown bool) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if disallowUnknown {
		decoder.DisallowUnknownFields()
	}
	if err := decoder.Decode(target); err != nil {
		writeTransactionsError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body or unsupported field")
		return false
	}
	return true
}

func parseNonNegativeInt(value string, fallback int) (int, bool) {
	if value == "" {
		return fallback, true
	}
	parsed, err := strconv.Atoi(value)
	if err != nil || parsed < 0 {
		return 0, false
	}
	return parsed, true
}

func writeTransactionsError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, transactionsErrorResponse{Error: code, Message: message})
}
