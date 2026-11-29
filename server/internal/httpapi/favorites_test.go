package httpapi

import (
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/favorites"
)

type fakeFavoritesService struct {
	list      []favorites.FavoriteTx
	listErr   error
	get       favorites.FavoriteTx
	getErr    error
	create    favorites.FavoriteTx
	createErr error
	patch     favorites.FavoriteTx
	patchErr  error
	deleteErr error
}

func newFakeFavoritesService() *fakeFavoritesService {
	return &fakeFavoritesService{}
}

func (f *fakeFavoritesService) List(context.Context, string) ([]favorites.FavoriteTx, error) {
	return f.list, f.listErr
}

func (f *fakeFavoritesService) Get(context.Context, string, string) (favorites.FavoriteTx, error) {
	return f.get, f.getErr
}

func (f *fakeFavoritesService) Create(context.Context, string, favorites.CreateInput) (favorites.FavoriteTx, error) {
	return f.create, f.createErr
}

func (f *fakeFavoritesService) Patch(context.Context, string, string, favorites.PatchInput) (favorites.FavoriteTx, error) {
	return f.patch, f.patchErr
}

func (f *fakeFavoritesService) Delete(context.Context, string, string) error {
	return f.deleteErr
}

func testFavoritesHandler(service FavoritesService) *FavoritesHandler {
	return NewFavoritesHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeFavoritesError(t *testing.T, recorder *httptest.ResponseRecorder) favoritesErrorResponse {
	t.Helper()
	var payload favoritesErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestFavoritesDuplicateName(t *testing.T) {
	service := &fakeFavoritesService{createErr: favorites.ErrNameExists}
	handler := testFavoritesHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/favorites",
		strings.NewReader(`{"name":"Coffee","type":"expense","amount_minor":300,"category":"Food","account_id":"00000000-0000-4000-8000-000000000002"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusConflict {
		t.Fatalf("status = %d, want 409", recorder.Code)
	}
	if body := decodeFavoritesError(t, recorder); body.Error != "name_exists" {
		t.Fatalf("error = %q, want name_exists", body.Error)
	}
}

func TestFavoritesRenameConflict(t *testing.T) {
	service := &fakeFavoritesService{patchErr: favorites.ErrNameExists}
	handler := testFavoritesHandler(service)

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/favorites/00000000-0000-4000-8000-000000000001",
		strings.NewReader(`{"name":"Taken"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusConflict {
		t.Fatalf("status = %d, want 409", recorder.Code)
	}
	if body := decodeFavoritesError(t, recorder); body.Error != "name_exists" {
		t.Fatalf("error = %q, want name_exists", body.Error)
	}
}

func TestFavoritesCreateResponse(t *testing.T) {
	now := time.Now().UTC()
	service := &fakeFavoritesService{
		create: favorites.FavoriteTx{
			ID:          "favorite",
			Name:        "Coffee",
			Type:        "expense",
			AmountMinor: 300,
			Category:    "Food",
			AccountID:   "00000000-0000-4000-8000-000000000002",
			CreatedAt:   now,
			UpdatedAt:   now,
			Revision:    1,
		},
	}
	handler := testFavoritesHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/favorites",
		strings.NewReader(`{"name":"Coffee","type":"expense","amount_minor":300,"category":"Food","account_id":"00000000-0000-4000-8000-000000000002"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response favorites.FavoriteTx
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.ID != "favorite" || response.Name != "Coffee" {
		t.Fatalf("unexpected response: %+v", response)
	}
}
