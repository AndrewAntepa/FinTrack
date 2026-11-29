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

	"github.com/andrew/fintrack/server/internal/goals"
	"github.com/andrew/fintrack/server/internal/transactions"
)

type fakeGoalsService struct {
	list           []goals.Goal
	listErr        error
	get            goals.Goal
	getErr         error
	createResult   goals.CreateResult
	createErr      error
	patch          goals.Goal
	patchErr       error
	deleteErr      error
	depositResult  goals.TransferResult
	depositErr     error
	withdrawResult goals.TransferResult
	withdrawErr    error
}

func newFakeGoalsService() *fakeGoalsService {
	return &fakeGoalsService{}
}

func (f *fakeGoalsService) List(context.Context, string, string) ([]goals.Goal, error) {
	return f.list, f.listErr
}

func (f *fakeGoalsService) Get(context.Context, string, string) (goals.Goal, error) {
	return f.get, f.getErr
}

func (f *fakeGoalsService) Create(context.Context, string, goals.CreateInput) (goals.CreateResult, error) {
	return f.createResult, f.createErr
}

func (f *fakeGoalsService) Patch(context.Context, string, string, goals.PatchInput) (goals.Goal, error) {
	return f.patch, f.patchErr
}

func (f *fakeGoalsService) Delete(context.Context, string, string) error {
	return f.deleteErr
}

func (f *fakeGoalsService) Deposit(context.Context, string, string, goals.TransferInput) (goals.TransferResult, error) {
	return f.depositResult, f.depositErr
}

func (f *fakeGoalsService) Withdraw(context.Context, string, string, goals.TransferInput) (goals.TransferResult, error) {
	return f.withdrawResult, f.withdrawErr
}

func testGoalsHandler(service GoalsService) *GoalsHandler {
	return NewGoalsHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeGoalsError(t *testing.T, recorder *httptest.ResponseRecorder) goalsErrorResponse {
	t.Helper()
	var payload goalsErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestGoalsPatchSavedAmountRejected(t *testing.T) {
	handler := testGoalsHandler(&fakeGoalsService{})

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/goals/00000000-0000-4000-8000-000000000001",
		strings.NewReader(`{"saved_amount_minor":100}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
}

func TestGoalsDeleteHasSavings(t *testing.T) {
	service := &fakeGoalsService{deleteErr: goals.ErrGoalHasSavings}
	handler := testGoalsHandler(service)

	request := httptest.NewRequest(
		http.MethodDelete,
		"/api/v1/goals/00000000-0000-4000-8000-000000000001",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Delete(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeGoalsError(t, recorder); body.Error != "goal_has_savings" {
		t.Fatalf("error = %q, want goal_has_savings", body.Error)
	}
}

func TestGoalsCrossUserNotFound(t *testing.T) {
	service := &fakeGoalsService{getErr: goals.ErrNotFound}
	handler := testGoalsHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/goals/00000000-0000-4000-8000-000000000001",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Get(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
	if body := decodeGoalsError(t, recorder); body.Error != "not_found" {
		t.Fatalf("error = %q, want not_found", body.Error)
	}
}

func TestGoalsDepositResponse(t *testing.T) {
	now := time.Now().UTC()
	service := &fakeGoalsService{
		depositResult: goals.TransferResult{
			Goal:       goals.Goal{ID: "goal", SavedAmountMinor: 5000, CreatedAt: now, UpdatedAt: now, Revision: 2},
			Tx:         transactions.Transaction{ID: "tx", Type: "goal_deposit", Category: "goal"},
			WasCreated: true,
		},
	}
	handler := testGoalsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/goals/goal/deposits",
		strings.NewReader(`{"account_id":"account","amount_minor":5000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000002"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Deposit(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response goals.TransferResult
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.Goal.ID != "goal" || response.Tx.ID != "tx" {
		t.Fatalf("unexpected response: %+v", response)
	}
}

func TestGoalsCreateInitialResponse(t *testing.T) {
	now := time.Now().UTC()
	service := &fakeGoalsService{
		createResult: goals.CreateResult{
			Goal:       goals.Goal{ID: "goal", SavedAmountMinor: 3000, CreatedAt: now, UpdatedAt: now, Revision: 1},
			InitialTx:  &transactions.Transaction{ID: "initial", Type: "goal_initial", Category: "goal"},
			WasCreated: true,
		},
	}
	handler := testGoalsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/goals",
		strings.NewReader(`{"name":"Goal","target_amount_minor":10000,"initial_saved_minor":3000,"from_account_id":"account","operation_id":"00000000-0000-4000-8000-000000000002"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response goals.CreateResult
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.Goal.ID != "goal" || response.InitialTx == nil || response.InitialTx.ID != "initial" {
		t.Fatalf("unexpected response: %+v", response)
	}
}
