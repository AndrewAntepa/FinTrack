package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/categories"
	"github.com/go-chi/chi/v5"
)

// CategoriesService is the subset of categories.Service used by HTTP handlers.
type CategoriesService interface {
	List(ctx context.Context, userID string) ([]categories.Category, error)
	Create(ctx context.Context, userID string, input categories.CreateInput) (categories.Category, error)
	Patch(ctx context.Context, userID, categoryID string, input categories.PatchInput) (categories.Category, error)
	Delete(ctx context.Context, userID, categoryID string) error
}

type CategoriesHandler struct {
	service CategoriesService
	logger  *slog.Logger
}

func NewCategoriesHandler(service CategoriesService, logger *slog.Logger) *CategoriesHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &CategoriesHandler{service: service, logger: logger}
}

type createCategoryRequest struct {
	Name      string  `json:"name"`
	Type      string  `json:"type"`
	Icon      *string `json:"icon"`
	Color     *string `json:"color"`
	SortOrder int32   `json:"sort_order"`
}

type patchCategoryRequest struct {
	Name      *string `json:"name"`
	Icon      *string `json:"icon"`
	Color     *string `json:"color"`
	SortOrder *int32  `json:"sort_order"`
}

type categoriesResponse struct {
	Items []categories.Category `json:"items"`
}

type categoriesErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *CategoriesHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeCategoriesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID)
	if err != nil {
		h.writeServiceError(w, err, "list categories failed")
		return
	}
	if items == nil {
		items = make([]categories.Category, 0)
	}
	writeJSON(w, http.StatusOK, categoriesResponse{Items: items})
}

func (h *CategoriesHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeCategoriesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createCategoryRequest
	if !decodeCategoriesJSON(w, r, &request, false) {
		return
	}
	category, err := h.service.Create(r.Context(), identity.UserID, categories.CreateInput{
		Name:      request.Name,
		Type:      request.Type,
		Icon:      request.Icon,
		Color:     request.Color,
		SortOrder: request.SortOrder,
	})
	if err != nil {
		h.writeServiceError(w, err, "create category failed")
		return
	}
	writeJSON(w, http.StatusCreated, category)
}

func (h *CategoriesHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeCategoriesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchCategoryRequest
	if !decodeCategoriesJSON(w, r, &request, true) {
		return
	}
	category, err := h.service.Patch(r.Context(), identity.UserID, chi.URLParam(r, "id"),
		categories.PatchInput{
			Name:      request.Name,
			Icon:      request.Icon,
			Color:     request.Color,
			SortOrder: request.SortOrder,
		})
	if err != nil {
		h.writeServiceError(w, err, "patch category failed")
		return
	}
	writeJSON(w, http.StatusOK, category)
}

func (h *CategoriesHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeCategoriesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete category failed")
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (h *CategoriesHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, categories.ErrNotFound):
		writeCategoriesError(w, http.StatusNotFound, "not_found", "category not found")
	case errors.Is(err, categories.ErrValidation):
		writeCategoriesError(w, http.StatusBadRequest, "validation_error", "invalid category payload")
	case errors.Is(err, categories.ErrNameExists):
		writeCategoriesError(w, http.StatusConflict, "name_exists", "category name already exists")
	default:
		h.logger.Error(logMessage, "error", err)
		writeCategoriesError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeCategoriesJSON(w http.ResponseWriter, r *http.Request, target any, disallowUnknown bool) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if disallowUnknown {
		decoder.DisallowUnknownFields()
	}
	if err := decoder.Decode(target); err != nil {
		writeCategoriesError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body or unsupported field")
		return false
	}
	return true
}

func writeCategoriesError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, categoriesErrorResponse{Error: code, Message: message})
}
