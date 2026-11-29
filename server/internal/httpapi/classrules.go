package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/classrules"
	"github.com/go-chi/chi/v5"
)

// ClassRulesService is the subset of classrules.Service used by HTTP handlers.
type ClassRulesService interface {
	List(ctx context.Context, userID string) ([]classrules.Rule, error)
	Get(ctx context.Context, userID, ruleID string) (classrules.Rule, error)
	Create(ctx context.Context, userID string, input classrules.CreateInput) (classrules.Rule, error)
	Patch(ctx context.Context, userID, ruleID string, input classrules.PatchInput) (classrules.Rule, error)
	Delete(ctx context.Context, userID, ruleID string) error
}

type ClassRulesHandler struct {
	service ClassRulesService
	logger  *slog.Logger
}

func NewClassRulesHandler(service ClassRulesService, logger *slog.Logger) *ClassRulesHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &ClassRulesHandler{service: service, logger: logger}
}

type createClassRuleRequest struct {
	Pattern      string `json:"pattern"`
	Category     string `json:"category"`
	SpendingType string `json:"spending_type"`
}

type patchClassRuleRequest struct {
	Pattern      *string `json:"pattern"`
	Category     *string `json:"category"`
	SpendingType *string `json:"spending_type"`
}

type classRulesResponse struct {
	Items []classrules.Rule `json:"items"`
}

type classRulesErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *ClassRulesHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeClassRulesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID)
	if err != nil {
		h.writeServiceError(w, err, "list classification rules failed")
		return
	}
	if items == nil {
		items = make([]classrules.Rule, 0)
	}

	writeJSON(w, http.StatusOK, classRulesResponse{Items: items})
}

func (h *ClassRulesHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeClassRulesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createClassRuleRequest
	if !decodeClassRulesJSON(w, r, &request, false) {
		return
	}

	rule, err := h.service.Create(r.Context(), identity.UserID, classrules.CreateInput{
		Pattern:      request.Pattern,
		Category:     request.Category,
		SpendingType: request.SpendingType,
	})
	if err != nil {
		h.writeServiceError(w, err, "create classification rule failed")
		return
	}

	writeJSON(w, http.StatusCreated, rule)
}

func (h *ClassRulesHandler) Get(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeClassRulesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	rule, err := h.service.Get(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "get classification rule failed")
		return
	}

	writeJSON(w, http.StatusOK, rule)
}

func (h *ClassRulesHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeClassRulesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchClassRuleRequest
	if !decodeClassRulesJSON(w, r, &request, true) {
		return
	}

	rule, err := h.service.Patch(r.Context(), identity.UserID, chi.URLParam(r, "id"), classrules.PatchInput{
		Pattern:      request.Pattern,
		Category:     request.Category,
		SpendingType: request.SpendingType,
	})
	if err != nil {
		h.writeServiceError(w, err, "patch classification rule failed")
		return
	}

	writeJSON(w, http.StatusOK, rule)
}

func (h *ClassRulesHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeClassRulesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete classification rule failed")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

func (h *ClassRulesHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, classrules.ErrNotFound):
		writeClassRulesError(w, http.StatusNotFound, "not_found", "classification rule not found")
	case errors.Is(err, classrules.ErrValidation):
		writeClassRulesError(w, http.StatusBadRequest, "validation_error", "invalid classification rule payload")
	default:
		h.logger.Error(logMessage, "error", err)
		writeClassRulesError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeClassRulesJSON(w http.ResponseWriter, r *http.Request, target any, disallowUnknown bool) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if disallowUnknown {
		decoder.DisallowUnknownFields()
	}
	if err := decoder.Decode(target); err != nil {
		writeClassRulesError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body or unsupported field")
		return false
	}
	return true
}

func writeClassRulesError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, classRulesErrorResponse{Error: code, Message: message})
}
