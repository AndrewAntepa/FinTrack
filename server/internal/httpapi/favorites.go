package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"github.com/andrew/fintrack/server/internal/favorites"
	"github.com/go-chi/chi/v5"
)

// FavoritesService is the subset of favorites.Service used by HTTP handlers.
type FavoritesService interface {
	List(ctx context.Context, userID string) ([]favorites.FavoriteTx, error)
	Get(ctx context.Context, userID, favoriteID string) (favorites.FavoriteTx, error)
	Create(ctx context.Context, userID string, input favorites.CreateInput) (favorites.FavoriteTx, error)
	Patch(ctx context.Context, userID, favoriteID string, input favorites.PatchInput) (favorites.FavoriteTx, error)
	Delete(ctx context.Context, userID, favoriteID string) error
}

type FavoritesHandler struct {
	service FavoritesService
	logger  *slog.Logger
}

func NewFavoritesHandler(service FavoritesService, logger *slog.Logger) *FavoritesHandler {
	if logger == nil {
		logger = slog.Default()
	}
	return &FavoritesHandler{service: service, logger: logger}
}

type createFavoriteRequest struct {
	Name         string  `json:"name"`
	Type         string  `json:"type"`
	AmountMinor  int64   `json:"amount_minor"`
	Category     string  `json:"category"`
	AccountID    string  `json:"account_id"`
	Note         *string `json:"note"`
	SpendingType *string `json:"spending_type"`
}

type patchFavoriteRequest struct {
	Name         *string `json:"name"`
	Type         *string `json:"type"`
	AmountMinor  *int64  `json:"amount_minor"`
	Category     *string `json:"category"`
	AccountID    *string `json:"account_id"`
	Note         *string `json:"note"`
	SpendingType *string `json:"spending_type"`
}

type favoritesResponse struct {
	Items []favorites.FavoriteTx `json:"items"`
}

type favoritesErrorResponse struct {
	Error   string `json:"error"`
	Message string `json:"message"`
}

func (h *FavoritesHandler) List(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeFavoritesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	items, err := h.service.List(r.Context(), identity.UserID)
	if err != nil {
		h.writeServiceError(w, err, "list favorites failed")
		return
	}
	if items == nil {
		items = make([]favorites.FavoriteTx, 0)
	}

	writeJSON(w, http.StatusOK, favoritesResponse{Items: items})
}

func (h *FavoritesHandler) Create(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeFavoritesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request createFavoriteRequest
	if !decodeFavoritesJSON(w, r, &request, false) {
		return
	}

	favorite, err := h.service.Create(r.Context(), identity.UserID, favorites.CreateInput{
		Name:         request.Name,
		Type:         request.Type,
		AmountMinor:  request.AmountMinor,
		Category:     request.Category,
		AccountID:    request.AccountID,
		Note:         request.Note,
		SpendingType: request.SpendingType,
	})
	if err != nil {
		h.writeServiceError(w, err, "create favorite failed")
		return
	}

	writeJSON(w, http.StatusCreated, favorite)
}

func (h *FavoritesHandler) Get(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeFavoritesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	favorite, err := h.service.Get(r.Context(), identity.UserID, chi.URLParam(r, "id"))
	if err != nil {
		h.writeServiceError(w, err, "get favorite failed")
		return
	}

	writeJSON(w, http.StatusOK, favorite)
}

func (h *FavoritesHandler) Patch(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeFavoritesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	var request patchFavoriteRequest
	if !decodeFavoritesJSON(w, r, &request, true) {
		return
	}

	favorite, err := h.service.Patch(r.Context(), identity.UserID, chi.URLParam(r, "id"), favorites.PatchInput{
		Name:         request.Name,
		Type:         request.Type,
		AmountMinor:  request.AmountMinor,
		Category:     request.Category,
		AccountID:    request.AccountID,
		Note:         request.Note,
		SpendingType: request.SpendingType,
	})
	if err != nil {
		h.writeServiceError(w, err, "patch favorite failed")
		return
	}

	writeJSON(w, http.StatusOK, favorite)
}

func (h *FavoritesHandler) Delete(w http.ResponseWriter, r *http.Request) {
	identity, ok := IdentityFromContext(r.Context())
	if !ok {
		writeFavoritesError(w, http.StatusUnauthorized, "unauthorized", "unauthorized")
		return
	}

	if err := h.service.Delete(r.Context(), identity.UserID, chi.URLParam(r, "id")); err != nil {
		h.writeServiceError(w, err, "delete favorite failed")
		return
	}

	w.WriteHeader(http.StatusNoContent)
}

func (h *FavoritesHandler) writeServiceError(w http.ResponseWriter, err error, logMessage string) {
	switch {
	case errors.Is(err, favorites.ErrNotFound):
		writeFavoritesError(w, http.StatusNotFound, "not_found", "favorite not found")
	case errors.Is(err, favorites.ErrAccountNotFound):
		writeFavoritesError(w, http.StatusNotFound, "account_not_found", "account not found")
	case errors.Is(err, favorites.ErrValidation):
		writeFavoritesError(w, http.StatusBadRequest, "validation_error", "invalid favorite payload")
	case errors.Is(err, favorites.ErrNameExists):
		writeFavoritesError(w, http.StatusConflict, "name_exists", "favorite name already exists")
	default:
		h.logger.Error(logMessage, "error", err)
		writeFavoritesError(w, http.StatusInternalServerError, "internal_error", "internal server error")
	}
}

func decodeFavoritesJSON(w http.ResponseWriter, r *http.Request, target any, disallowUnknown bool) bool {
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	decoder := json.NewDecoder(r.Body)
	if disallowUnknown {
		decoder.DisallowUnknownFields()
	}
	if err := decoder.Decode(target); err != nil {
		writeFavoritesError(w, http.StatusBadRequest, "invalid_request", "invalid JSON body or unsupported field")
		return false
	}
	return true
}

func writeFavoritesError(w http.ResponseWriter, status int, code, message string) {
	writeJSON(w, status, favoritesErrorResponse{Error: code, Message: message})
}
