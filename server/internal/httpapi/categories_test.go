package httpapi

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/andrew/fintrack/server/internal/categories"
	"github.com/go-chi/chi/v5"
)

type fakeCategoriesService struct {
	list      []categories.Category
	created   categories.Category
	createIn  categories.CreateInput
	patchIn   categories.PatchInput
	patchID   string
	deleteID  string
	createErr error
}

func newFakeCategoriesService() *fakeCategoriesService {
	return &fakeCategoriesService{}
}

func (f *fakeCategoriesService) List(context.Context, string) ([]categories.Category, error) {
	return f.list, nil
}

func (f *fakeCategoriesService) Create(_ context.Context, _ string, input categories.CreateInput) (categories.Category, error) {
	f.createIn = input
	return f.created, f.createErr
}

func (f *fakeCategoriesService) Patch(_ context.Context, _, categoryID string, input categories.PatchInput) (categories.Category, error) {
	f.patchID = categoryID
	f.patchIn = input
	return f.created, nil
}

func (f *fakeCategoriesService) Delete(_ context.Context, _, categoryID string) error {
	f.deleteID = categoryID
	return nil
}

func TestCategoriesListReturnsItems(t *testing.T) {
	icon := "🍔"
	service := &fakeCategoriesService{list: []categories.Category{{
		ID:        "00000000-0000-4000-8000-000000000001",
		Name:      "Еда",
		Type:      "expense",
		Icon:      &icon,
		SortOrder: 0,
	}}}
	handler := NewCategoriesHandler(service, nil)

	request := httptest.NewRequest(http.MethodGet, "/api/v1/categories", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.List(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
	var response categoriesResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if len(response.Items) != 1 || response.Items[0].Name != "Еда" {
		t.Fatalf("unexpected items: %+v", response.Items)
	}
}

func TestCategoriesCreateAndPatch(t *testing.T) {
	service := &fakeCategoriesService{created: categories.Category{
		ID:   "00000000-0000-4000-8000-000000000002",
		Name: "Кофе",
		Type: "expense",
	}}
	handler := NewCategoriesHandler(service, nil)

	request := httptest.NewRequest(http.MethodPost, "/api/v1/categories",
		strings.NewReader(`{"name":"Кофе","type":"expense","icon":"☕","color":"#E67700","sort_order":3}`))
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("create status = %d, want 201", recorder.Code)
	}
	if service.createIn.Name != "Кофе" || service.createIn.Type != "expense" ||
		service.createIn.Icon == nil || *service.createIn.Icon != "☕" ||
		service.createIn.SortOrder != 3 {
		t.Fatalf("unexpected create input: %+v", service.createIn)
	}

	patch := httptest.NewRequest(http.MethodPatch,
		"/api/v1/categories/00000000-0000-4000-8000-000000000002",
		strings.NewReader(`{"name":"Кофе и чай"}`))
	patch = withIdentity(patch, "00000000-0000-0000-0000-000000000001")
	patchRecorder := httptest.NewRecorder()
	handler.Patch(patchRecorder, patch)

	if patchRecorder.Code != http.StatusOK {
		t.Fatalf("patch status = %d, want 200", patchRecorder.Code)
	}
	if service.patchIn.Name == nil || *service.patchIn.Name != "Кофе и чай" {
		t.Fatalf("unexpected patch input: %+v", service.patchIn)
	}
}

func TestCategoriesDelete(t *testing.T) {
	service := &fakeCategoriesService{}
	handler := NewCategoriesHandler(service, nil)

	router := chi.NewRouter()
	router.Delete("/api/v1/categories/{id}", handler.Delete)

	request := httptest.NewRequest(http.MethodDelete,
		"/api/v1/categories/00000000-0000-4000-8000-000000000003", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	router.ServeHTTP(recorder, request)

	if recorder.Code != http.StatusNoContent {
		t.Fatalf("status = %d, want 204", recorder.Code)
	}
	if service.deleteID != "00000000-0000-4000-8000-000000000003" {
		t.Fatalf("delete id = %q", service.deleteID)
	}
}
