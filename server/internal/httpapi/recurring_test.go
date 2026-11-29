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

	"github.com/andrew/fintrack/server/internal/recurring"
)

type fakeRecurringService struct {
	list      []recurring.RecurringTx
	listErr   error
	get       recurring.RecurringTx
	getErr    error
	create    recurring.RecurringTx
	createErr error
	patch     recurring.RecurringTx
	patchErr  error
	deleteErr error
}

func newFakeRecurringService() *fakeRecurringService {
	return &fakeRecurringService{}
}

func (f *fakeRecurringService) List(context.Context, string, string) ([]recurring.RecurringTx, error) {
	return f.list, f.listErr
}

func (f *fakeRecurringService) Get(context.Context, string, string) (recurring.RecurringTx, error) {
	return f.get, f.getErr
}

func (f *fakeRecurringService) Create(context.Context, string, recurring.CreateInput) (recurring.RecurringTx, error) {
	return f.create, f.createErr
}

func (f *fakeRecurringService) Patch(context.Context, string, string, recurring.PatchInput) (recurring.RecurringTx, error) {
	return f.patch, f.patchErr
}

func (f *fakeRecurringService) Delete(context.Context, string, string) error {
	return f.deleteErr
}

func testRecurringHandler(service RecurringService) *RecurringHandler {
	return NewRecurringHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeRecurringError(t *testing.T, recorder *httptest.ResponseRecorder) recurringErrorResponse {
	t.Helper()
	var payload recurringErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestRecurringCreateResponse(t *testing.T) {
	now := time.Now().UTC()
	service := &fakeRecurringService{
		create: recurring.RecurringTx{
			ID:          "recurring",
			Type:        "expense",
			AmountMinor: 5000,
			Category:    "Rent",
			AccountID:   "00000000-0000-4000-8000-000000000002",
			Frequency:   "monthly",
			StartOn:     "2026-12-01",
			NextRunOn:   "2026-12-01",
			IsActive:    true,
			CreatedAt:   now,
			UpdatedAt:   now,
			Revision:    1,
		},
	}
	handler := testRecurringHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/recurring",
		strings.NewReader(`{"type":"expense","amount_minor":5000,"category":"Rent","account_id":"00000000-0000-4000-8000-000000000002","frequency":"monthly","start_on":"2026-12-01"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response recurring.RecurringTx
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.ID != "recurring" || response.NextRunOn != "2026-12-01" {
		t.Fatalf("unexpected response: %+v", response)
	}
}

func TestRecurringTypePatchRejected(t *testing.T) {
	handler := testRecurringHandler(&fakeRecurringService{})

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/recurring/00000000-0000-4000-8000-000000000001",
		strings.NewReader(`{"type":"income"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
}

func TestRecurringCrossUserNotFound(t *testing.T) {
	service := &fakeRecurringService{getErr: recurring.ErrNotFound}
	handler := testRecurringHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/recurring/00000000-0000-4000-8000-000000000001",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Get(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
	if body := decodeRecurringError(t, recorder); body.Error != "not_found" {
		t.Fatalf("error = %q, want not_found", body.Error)
	}
}

func TestRecurringInvalidActiveFilter(t *testing.T) {
	service := &fakeRecurringService{listErr: recurring.ErrValidation}
	handler := testRecurringHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/recurring?is_active=maybe",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.List(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
}
