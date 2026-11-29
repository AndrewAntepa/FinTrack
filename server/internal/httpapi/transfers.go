package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/transfers"
)

// TransfersService is the subset of transfers.Service used by HTTP handlers.
type TransfersService interface {
	Transfer(ctx context.Context, userID string, input transfers.TransferInput) (transfers.TransferResult, bool, error)
	CreditCardRepayment(ctx context.Context, userID string, input transfers.CreditCardRepaymentInput) (transfers.CreditCardRepaymentResult, bool, error)
}

type TransfersHandler struct {
	service TransfersService
	logger  *slog.Logger
}

func NewTransfersHandler(service TransfersService, logger *slog.Logger) *TransfersHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &TransfersHandler{service: service, logger: logger}
}

type transferRequest struct {
	FromAccountID string  `json:"from_account_id"`
	ToAccountID   string  `json:"to_account_id"`
	AmountMinor   int64   `json:"amount_minor"`
	OccurredOn    string  `json:"occurred_on"`
	Note          *string `json:"note"`
	OperationID   string  `json:"operation_id"`
	OpGroupID     *string `json:"op_group_id"`
}

type creditCardRepaymentRequest struct {
	FromAccountID   string  `json:"from_account_id"`
	CreditAccountID string  `json:"credit_account_id"`
	AmountMinor     int64   `json:"amount_minor"`
	OccurredOn      string  `json:"occurred_on"`
	Note            *string `json:"note"`
	OperationID     string  `json:"operation_id"`
	OpGroupID       *string `json:"op_group_id"`
}

type transfersErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *TransfersHandler) Transfer(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeTransfersError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request transferRequest
	if !decodeTransfersJSON(w, r, &request) {
		return
	}

	result, created, err := h.service.Transfer(r.Context(), identity.UserID, transfers.TransferInput{
		FromAccountID: request.FromAccountID,
		ToAccountID:   request.ToAccountID,
		AmountMinor:   request.AmountMinor,
		OccurredOn:    request.OccurredOn,
		Note:          request.Note,
		OperationID:   request.OperationID,
		OpGroupID:     request.OpGroupID,
	})
	if err != nil {
		h.writeServiceError(w, err, "transfer failed")
		return
	}

	status := http.StatusOK
	if created {
		status = http.StatusCreated
	}
	writeJSON(w, status, result)
}

func (h *TransfersHandler) CreditCardRepayment(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeTransfersError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request creditCardRepaymentRequest
	if !decodeTransfersJSON(w, r, &request) {
		return
	}

	result, created, err := h.service.CreditCardRepayment(r.Context(), identity.UserID, transfers.CreditCardRepaymentInput{
		FromAccountID:   request.FromAccountID,
		CreditAccountID: request.CreditAccountID,
		AmountMinor:     request.AmountMinor,
		OccurredOn:      request.OccurredOn,
		Note:            request.Note,
		OperationID:     request.OperationID,
		OpGroupID:       request.OpGroupID,
	})
	if err != nil {
		h.writeServiceError(w, err, "credit card repayment failed")
		return
	}

	status := http.StatusOK
	if created {
		status = http.StatusCreated
	}
	writeJSON(w, status, result)
}

func (h *TransfersHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, transfers.ErrSameAccount):
		writeTransfersError(w, http.StatusBadRequest, "same_account", "from and to accounts must differ")
	case errors.Is(err, transfers.ErrTransferFromCreditCard):
		writeTransfersError(w, http.StatusBadRequest, "transfer_from_credit_card", "transfers from a credit card are forbidden")
	case errors.Is(err, transfers.ErrInsufficientFunds):
		writeTransfersError(w, http.StatusBadRequest, "insufficient_funds", "insufficient funds on the source account")
	case errors.Is(err, transfers.ErrUseCreditCardRepaymentEndpoint):
		writeTransfersError(w, http.StatusBadRequest, "use_credit_card_repayment_endpoint", "use /credit-card-repayments for credit card targets")
	case errors.Is(err, transfers.ErrOverpayment):
		writeTransfersError(w, http.StatusBadRequest, "overpayment", "repayment exceeds the credit card debt")
	case errors.Is(err, transfers.ErrInvalidCreditAccount):
		writeTransfersError(w, http.StatusBadRequest, "invalid_credit_account", "target account must be a credit card")
	case errors.Is(err, transfers.ErrAccountNotFound):
		writeTransfersError(w, http.StatusNotFound, "account_not_found", "account not found")
	case errors.Is(err, transfers.ErrValidation):
		writeTransfersError(w, http.StatusBadRequest, "validation_error", "invalid transfer payload")
	case errors.Is(err, transfers.ErrOperationConflict):
		writeTransfersError(w, http.StatusConflict, "operation_conflict", "operation_id is already used")
	default:
		h.logger.Error(logMessage, "error", err)
		writeTransfersError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeTransfersJSON(w http.ResponseWriter, r *http.Request, target any) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	if err := json.NewDecoder(r.Body).Decode(target); err != nil {
		writeTransfersError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body")
		return false
	}
	return true
}

func writeTransfersError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, transfersErrorResponse{Error: code, Message: message})
}
