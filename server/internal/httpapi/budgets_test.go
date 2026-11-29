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

	"github.com/andrew/fintrack/server/internal/budgets"
)

type fakeBudgetsService struct {
	list      []budgets.Budget
	listErr   error
	get       budgets.Budget
	getErr    error
	create    budgets.Budget
	createErr error
	patch     budgets.Budget
	patchErr  error
	deleteErr error
}

func newFakeBudgetsService() *fakeBudgetsService {
	return &fakeBudgetsService{}
}

func (f *fakeBudgetsService) List(context.Context, string) ([]budgets.Budget, error) {
	return f.list, f.listErr
}

func (f *fakeBudgetsService) Get(context.Context, string, string) (budgets.Budget, error) {
	return f.get, f.getErr
}

func (f *fakeBudgetsService) Create(context.Context, string, budgets.CreateInput) (budgets.Budget, error) {
	return f.create, f.createErr
}

func (f *fakeBudgetsService) Patch(context.Context, string, string, budgets.PatchInput) (budgets.Budget, error) {
	return f.patch, f.patchErr
}

func (f *fakeBudgetsService) Delete(context.Context, string, string) error {
	return f.deleteErr
}

func testBudgetsHandler(service BudgetsService) *BudgetsHandler {
	return NewBudgetsHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeBudgetsError(t *testing.T, recorder *httptest.ResponseRecorder) budgetsErrorResponse {
	t.Helper()
	var payload budgetsErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestBudgetsThresholdValidation(t *testing.T) {
	service := &fakeBudgetsService{createErr: budgets.ErrValidation}
	handler := testBudgetsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/budgets",
		strings.NewReader(`{"category":"Food","limit_minor":100000,"warning_threshold_percent":101}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeBudgetsError(t, recorder); body.Error != "validation_error" {
		t.Fatalf("error = %q, want validation_error", body.Error)
	}
}

func TestBudgetsCrossUserNotFound(t *testing.T) {
	service := &fakeBudgetsService{getErr: budgets.ErrNotFound}
	handler := testBudgetsHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/budgets/00000000-0000-4000-8000-000000000001",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Get(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
	if body := decodeBudgetsError(t, recorder); body.Error != "not_found" {
		t.Fatalf("error = %q, want not_found", body.Error)
	}
}

func TestBudgetsCreateResponse(t *testing.T) {
	now := time.Now().UTC()
	service := &fakeBudgetsService{
		create: budgets.Budget{
			ID:                      "budget",
			Category:                "Food",
			LimitMinor:              100000,
			IsActive:                true,
			WarningThresholdPercent: 80,
			CreatedAt:               now,
			UpdatedAt:               now,
			Revision:                1,
		},
	}
	handler := testBudgetsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/budgets",
		strings.NewReader(`{"category":"Food","limit_minor":100000}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response budgets.Budget
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.ID != "budget" || response.LimitMinor != 100000 {
		t.Fatalf("unexpected response: %+v", response)
	}
}
