package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/goals"
	"github.com/go-chi/chi/v5"
)

// GoalsService is the subset of goals.Service used by HTTP handlers.
type GoalsService interface {
	List(ctx context.Context, userID, status string) ([]goals.Goal, error)
	Get(ctx context.Context, userID, goalID string) (goals.Goal, error)
	Create(ctx context.Context, userID string, input goals.CreateInput) (goals.CreateResult, error)
	Patch(ctx context.Context, userID, goalID string, input goals.PatchInput) (goals.Goal, error)
	Delete(ctx context.Context, userID, goalID string) error
	Deposit(ctx context.Context, userID, goalID string, input goals.TransferInput) (goals.TransferResult, error)
	Withdraw(ctx context.Context, userID, goalID string, input goals.TransferInput) (goals.TransferResult, error)
}

type GoalsHandler struct {
	service GoalsService
	logger  *slog.Logger
}

func NewGoalsHandler(service GoalsService, logger *slog.Logger) *GoalsHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &GoalsHandler{service: service, logger: logger}
}

type createGoalRequest struct {
	Name              string  `json:"name"`
	TargetAmountMinor int64   `json:"target_amount_minor"`
	TargetOn          *string `json:"target_on"`
	Description       *string `json:"description"`
	Icon              *string `json:"icon"`
	Priority          *string `json:"priority"`
	IncludeInTotal    *bool   `json:"include_in_total"`
	InitialSavedMinor *int64  `json:"initial_saved_minor"`
	FromAccountID     string  `json:"from_account_id"`
	OperationID       string  `json:"operation_id"`
}

type patchGoalRequest struct {
	Name              *string `json:"name"`
	TargetAmountMinor *int64  `json:"target_amount_minor"`
	TargetOn          *string `json:"target_on"`
	Description       *string `json:"description"`
	Icon              *string `json:"icon"`
	Priority          *string `json:"priority"`
	IncludeInTotal    *bool   `json:"include_in_total"`
}

type goalTransferRequest struct {
	AccountID   string  `json:"account_id"`
	AmountMinor int64   `json:"amount_minor"`
	OccurredOn  string  `json:"occurred_on"`
	Note        *string `json:"note"`
	OperationID string  `json:"operation_id"`
}

type goalsResponse struct {
	Items []goals.Goal `json:"items"`
}

type goalsErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *GoalsHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeGoalsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID, r.URL.Query().Get("status"))
	if err != nil {
		h.writeServiceError(w, err, "list goals failed")
		return
	}
	if items == nil {
		items = make([]goals.Goal, 0)
	}

	writeJSON(w, http.StatusOK, goalsResponse{Items: items})
}

func (h *GoalsHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeGoalsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createGoalRequest
	if !decodeGoalsJSON(w, r, &request, false) {
		return
	}

	priority := "medium"
	if request.Priority != nil {
		priority = *request.Priority
	}
	includeInTotal := true
	if request.IncludeInTotal != nil {
		includeInTotal = *request.IncludeInTotal
	}
	initialSaved := int64(0)
	if request.InitialSavedMinor != nil {
		initialSaved = *request.InitialSavedMinor
	}

	result, err := h.service.Create(r.Context(), identity.UserID, goals.CreateInput{
		Name:              request.Name,
		TargetAmountMinor: request.TargetAmountMinor,
		TargetOn:          request.TargetOn,
		Description:       request.Description,
		Icon:              request.Icon,
		Priority:          priority,
		IncludeInTotal:    includeInTotal,
		InitialSavedMinor: initialSaved,
		FromAccountID:     request.FromAccountID,
		OperationID:       request.OperationID,
	})
	if err != nil {
		h.writeServiceError(w, err, "create goal failed")
		return
	}

	status := http.StatusOK
	if result.WasCreated {
		status = http.StatusCreated
	}
	writeJSON(w, status, result)
}

func (h *GoalsHandler) Get(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeGoalsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	goal, err := h.service.Get(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "get goal failed")
		return
	}

	writeJSON(w, http.StatusOK, goal)
}

func (h *GoalsHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeGoalsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchGoalRequest
	if !decodeGoalsJSON(w, r, &request, true) {
		return
	}

	goal, err := h.service.Patch(r.Context(), identity.UserID, chi.URLParam(r, "id"), goals.PatchInput{
		Name:              request.Name,
		TargetAmountMinor: request.TargetAmountMinor,
		TargetOn:          request.TargetOn,
		Description:       request.Description,
		Icon:              request.Icon,
		Priority:          request.Priority,
		IncludeInTotal:    request.IncludeInTotal,
	})
	if err != nil {
		h.writeServiceError(w, err, "patch goal failed")
		return
	}

	writeJSON(w, http.StatusOK, goal)
}

func (h *GoalsHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeGoalsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete goal failed")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

func (h *GoalsHandler) Deposit(w http.ResponseWriter, r *http.Request) {
	h.transfer(w, r, true)
}

func (h *GoalsHandler) Withdraw(w http.ResponseWriter, r *http.Request) {
	h.transfer(w, r, false)
}

func (h *GoalsHandler) transfer(w http.ResponseWriter, r *http.Request, isDeposit bool) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeGoalsError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request goalTransferRequest
	if !decodeGoalsJSON(w, r, &request, false) {
		return
	}

	input := goals.TransferInput{
		AccountID:   request.AccountID,
		AmountMinor: request.AmountMinor,
		OccurredOn:  request.OccurredOn,
		Note:        request.Note,
		OperationID: request.OperationID,
	}

	var (
		result goals.TransferResult
		err    error
	)
	if isDeposit {
		result, err = h.service.Deposit(r.Context(), identity.UserID, chi.URLParam(r, "id"), input)
	} else {
		result, err = h.service.Withdraw(r.Context(), identity.UserID, chi.URLParam(r, "id"), input)
	}
	if err != nil {
		h.writeServiceError(w, err, "goal transfer failed")
		return
	}

	status := http.StatusOK
	if result.WasCreated {
		status = http.StatusCreated
	}
	writeJSON(w, status, result)
}

func (h *GoalsHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, goals.ErrNotFound):
		writeGoalsError(w, http.StatusNotFound, "not_found", "goal not found")
	case errors.Is(err, goals.ErrAccountNotFound):
		writeGoalsError(w, http.StatusNotFound, "account_not_found", "account not found")
	case errors.Is(err, goals.ErrValidation):
		writeGoalsError(w, http.StatusBadRequest, "validation_error", "invalid goal payload")
	case errors.Is(err, goals.ErrInsufficientFunds):
		writeGoalsError(w, http.StatusBadRequest, "insufficient_funds", "insufficient funds on the source account")
	case errors.Is(err, goals.ErrInsufficientSaved):
		writeGoalsError(w, http.StatusBadRequest, "insufficient_saved", "withdrawal exceeds the saved amount")
	case errors.Is(err, goals.ErrGoalHasSavings):
		writeGoalsError(w, http.StatusBadRequest, "goal_has_savings", "withdraw all savings before deleting the goal")
	case errors.Is(err, goals.ErrOperationConflict):
		writeGoalsError(w, http.StatusConflict, "operation_conflict", "operation_id is already used")
	default:
		h.logger.Error(logMessage, "error", err)
		writeGoalsError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeGoalsJSON(w http.ResponseWriter, r *http.Request, target any, disallowUnknown bool) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if disallowUnknown {
		decoder.DisallowUnknownFields()
	}
	if err := decoder.Decode(target); err != nil {
		writeGoalsError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body or unsupported field")
		return false
	}
	return true
}

func writeGoalsError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, goalsErrorResponse{Error: code, Message: message})
}
