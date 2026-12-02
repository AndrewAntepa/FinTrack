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

	"github.com/andrew/fintrack/server/internal/sync"
)

type fakeSyncService struct {
	result   sync.PullResult
	err      error
	userID   string
	deviceID string
	input    sync.PullInput

	pushResult sync.PushResult
	pushErr    error
	pushOps    []sync.PushOperation
}

func newFakeSyncService() *fakeSyncService {
	return &fakeSyncService{}
}

func (f *fakeSyncService) Pull(_ context.Context, userID, deviceID string, input sync.PullInput) (sync.PullResult, error) {
	f.userID = userID
	f.deviceID = deviceID
	f.input = input
	return f.result, f.err
}

func (f *fakeSyncService) Push(_ context.Context, userID, deviceID string, operations []sync.PushOperation) (sync.PushResult, error) {
	f.userID = userID
	f.deviceID = deviceID
	f.pushOps = operations
	return f.pushResult, f.pushErr
}

func testSyncHandler(service SyncService) *SyncHandler {
	return NewSyncHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeSyncError(t *testing.T, recorder *httptest.ResponseRecorder) syncErrorResponse {
	t.Helper()
	var payload syncErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestSyncPullParsesCursor(t *testing.T) {
	now := time.Date(2026, 11, 23, 10, 0, 0, 0, time.UTC)
	service := &fakeSyncService{
		result: sync.PullResult{
			Changes:    sync.Changes{},
			NextCursor: sync.Cursor{UpdatedAt: now, ID: "00000000-0000-4000-8000-000000000010"},
			ServerTime: now,
		},
	}
	handler := testSyncHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/sync/pull?since=2026-11-22T09:30:00Z&since_id=00000000-0000-4000-8000-000000000001&limit=50",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Pull(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", recorder.Code, recorder.Body.String())
	}
	if service.userID != "00000000-0000-0000-0000-000000000001" {
		t.Fatalf("user id = %q", service.userID)
	}
	if service.input.Limit != 50 {
		t.Fatalf("limit = %d, want 50", service.input.Limit)
	}
	if service.input.SinceID != "00000000-0000-4000-8000-000000000001" {
		t.Fatalf("since_id = %q", service.input.SinceID)
	}
	wantSince := time.Date(2026, 11, 22, 9, 30, 0, 0, time.UTC)
	if !service.input.Since.Equal(wantSince) {
		t.Fatalf("since = %v, want %v", service.input.Since, wantSince)
	}

	var response sync.PullResult
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.HasMore || response.RequiresFullResync {
		t.Fatalf("unexpected flags: %+v", response)
	}
	if response.NextCursor.ID != "00000000-0000-4000-8000-000000000010" {
		t.Fatalf("next cursor = %+v", response.NextCursor)
	}
}

func TestSyncPullInvalidSince(t *testing.T) {
	handler := testSyncHandler(&fakeSyncService{})

	request := httptest.NewRequest(http.MethodGet, "/api/v1/sync/pull?since=yesterday", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Pull(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeSyncError(t, recorder); body.Error != "invalid_request" {
		t.Fatalf("error = %q, want invalid_request", body.Error)
	}
}

func TestSyncPullInvalidLimit(t *testing.T) {
	handler := testSyncHandler(&fakeSyncService{})

	request := httptest.NewRequest(http.MethodGet, "/api/v1/sync/pull?limit=0", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Pull(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
}

func TestSyncPullValidationError(t *testing.T) {
	service := &fakeSyncService{err: sync.ErrValidation}
	handler := testSyncHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/sync/pull?since_id=not-a-uuid",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Pull(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeSyncError(t, recorder); body.Error != "invalid_request" {
		t.Fatalf("error = %q, want invalid_request", body.Error)
	}
}

func TestSyncPullRequiresFullResync(t *testing.T) {
	now := time.Date(2026, 11, 23, 10, 0, 0, 0, time.UTC)
	service := &fakeSyncService{
		result: sync.PullResult{
			Changes:            sync.Changes{},
			NextCursor:         sync.Cursor{UpdatedAt: now, ID: "00000000-0000-0000-0000-000000000000"},
			RequiresFullResync: true,
			ServerTime:         now,
		},
	}
	handler := testSyncHandler(service)

	request := httptest.NewRequest(http.MethodGet, "/api/v1/sync/pull?since=2020-01-01T00:00:00Z", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Pull(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
	var response sync.PullResult
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if !response.RequiresFullResync {
		t.Fatalf("requires_full_resync = false, want true")
	}
}

func TestSyncPullUnauthorized(t *testing.T) {
	handler := testSyncHandler(&fakeSyncService{})

	request := httptest.NewRequest(http.MethodGet, "/api/v1/sync/pull", nil)
	recorder := httptest.NewRecorder()

	handler.Pull(recorder, request)

	if recorder.Code != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", recorder.Code)
	}
}

func TestSyncPushResponse(t *testing.T) {
	now := time.Date(2026, 11, 23, 10, 0, 0, 0, time.UTC)
	service := &fakeSyncService{
		pushResult: sync.PushResult{
			Results: []sync.OperationResult{
				{OperationID: "00000000-0000-4000-8000-000000000001", Status: "applied"},
			},
			ServerTime: now,
		},
	}
	handler := testSyncHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/sync/push",
		strings.NewReader(`{"operations":[{"operation_id":"00000000-0000-4000-8000-000000000001","entity":"account","action":"create","client_updated_at":"2026-11-23T10:00:00Z","data":{"name":"Cash","type":"cash"}}]}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Push(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", recorder.Code, recorder.Body.String())
	}
	if len(service.pushOps) != 1 || service.pushOps[0].Entity != "account" {
		t.Fatalf("unexpected operations: %+v", service.pushOps)
	}
	var response sync.PushResult
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if len(response.Results) != 1 || response.Results[0].Status != "applied" {
		t.Fatalf("unexpected response: %+v", response)
	}
}

func TestSyncPushDeviceMismatch(t *testing.T) {
	handler := testSyncHandler(&fakeSyncService{})

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/sync/push",
		strings.NewReader(`{"device_id":"00000000-0000-4000-8000-000000000099","operations":[]}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Push(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
}

func TestSyncPushRejectsTooManyOperations(t *testing.T) {
	handler := testSyncHandler(&fakeSyncService{})

	var body strings.Builder
	body.WriteString(`{"operations":[`)
	for i := 0; i < maxSyncPushOperations+1; i++ {
		if i > 0 {
			body.WriteByte(',')
		}
		body.WriteString(`{}`)
	}
	body.WriteString(`]}`)

	request := httptest.NewRequest(http.MethodPost, "/api/v1/sync/push",
		strings.NewReader(body.String()))
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Push(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeSyncError(t, recorder); body.Error != "invalid_request" {
		t.Fatalf("error = %q, want invalid_request", body.Error)
	}
}

func TestSyncPushInvalidBody(t *testing.T) {
	handler := testSyncHandler(&fakeSyncService{})

	request := httptest.NewRequest(http.MethodPost, "/api/v1/sync/push", strings.NewReader(`{`))
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Push(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
}
