package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

type fakeRecurringGenerator struct {
	generated int
	skipped   int
	err       error
	calls     int
	lastToday time.Time
}

func newFakeRecurringGenerator() *fakeRecurringGenerator {
	return &fakeRecurringGenerator{}
}

func (f *fakeRecurringGenerator) RunOnce(_ context.Context, today time.Time) (int, int, error) {
	f.calls++
	f.lastToday = today
	return f.generated, f.skipped, f.err
}

func testAdminHandler(generator RecurringGenerator) *AdminHandler {
	return NewAdminHandler(generator, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func TestAdminRunRecurring(t *testing.T) {
	generator := &fakeRecurringGenerator{generated: 3, skipped: 2}
	handler := testAdminHandler(generator)

	request := httptest.NewRequest(http.MethodPost, "/api/v1/admin/run-recurring", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.RunRecurring(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", recorder.Code, recorder.Body.String())
	}
	var response runRecurringResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.Generated != 3 || response.Skipped != 2 {
		t.Fatalf("unexpected response: %+v", response)
	}
	if generator.calls != 1 {
		t.Fatalf("calls = %d, want 1", generator.calls)
	}
}

func TestAdminRunRecurringUnauthorized(t *testing.T) {
	handler := testAdminHandler(newFakeRecurringGenerator())

	request := httptest.NewRequest(http.MethodPost, "/api/v1/admin/run-recurring", nil)
	recorder := httptest.NewRecorder()

	handler.RunRecurring(recorder, request)

	if recorder.Code != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", recorder.Code)
	}
}

func TestAdminRunRecurringError(t *testing.T) {
	handler := testAdminHandler(&fakeRecurringGenerator{err: errors.New("boom")})

	request := httptest.NewRequest(http.MethodPost, "/api/v1/admin/run-recurring", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.RunRecurring(recorder, request)

	if recorder.Code != http.StatusInternalServerError {
		t.Fatalf("status = %d, want 500", recorder.Code)
	}
}
