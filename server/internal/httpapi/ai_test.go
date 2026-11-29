package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	aisvc "github.com/andrew/fintrack/server/internal/ai"
	"github.com/andrew/fintrack/server/internal/auth"
)

type fakeAIHealthService struct {
	status aisvc.HealthStatus
	err    error
}

func (f fakeAIHealthService) Health(context.Context) (aisvc.HealthStatus, error) {
	return f.status, f.err
}

const aiTestToken = "ai-test-token"

func newAITestServer(t *testing.T, enabled bool, service AIHealthService, snapshots ...AISnapshotService) *httptest.Server {
	t.Helper()

	var snapshotService AISnapshotService
	if len(snapshots) > 0 {
		snapshotService = snapshots[0]
	}
	return newAITestServerWithServices(t, enabled, service, snapshotService, nil)
}

func newAITestServerWithServices(t *testing.T, enabled bool, service AIHealthService,
	snapshots AISnapshotService, chat AIChatService) *httptest.Server {
	t.Helper()

	authService := newFakeAuthService()
	authService.devices[aiTestToken] = fakeDevice{
		identity: auth.Identity{
			UserID:     "00000000-0000-0000-0000-000000000001",
			DeviceID:   "ai-test-device",
			DeviceName: "AI test device",
			Platform:   "pc",
		},
	}

	logger := slog.New(slog.NewTextHandler(io.Discard, nil))
	handler := NewAIHandler(service, snapshots, chat, enabled, logger)
	return httptest.NewServer(newTestRouterWithAI(authService, handler))
}

func TestAIHealthRequiresAuth(t *testing.T) {
	server := newAITestServer(t, true, fakeAIHealthService{})
	defer server.Close()

	response := doRequest(t, http.MethodGet, server.URL+"/api/v1/ai/health", "", "")
	defer response.Body.Close()

	if response.StatusCode != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", response.StatusCode)
	}
}

func TestAIHealthEnabled(t *testing.T) {
	server := newAITestServer(t, true, fakeAIHealthService{
		status: aisvc.HealthStatus{
			Available: true,
			Model:     "gemma3:1b",
			Loaded:    true,
		},
	})
	defer server.Close()

	response := doRequest(t, http.MethodGet, server.URL+"/api/v1/ai/health", "", aiTestToken)
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", response.StatusCode)
	}

	var payload aiHealthResponse
	if err := json.NewDecoder(response.Body).Decode(&payload); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if !payload.Available || !payload.Loaded || payload.Model != "gemma3:1b" {
		t.Fatalf("unexpected payload: %+v", payload)
	}
}

func TestAIHealthOllamaUnavailable(t *testing.T) {
	server := newAITestServer(t, true, fakeAIHealthService{
		err: errors.New("connection refused"),
	})
	defer server.Close()

	response := doRequest(t, http.MethodGet, server.URL+"/api/v1/ai/health", "", aiTestToken)
	if response.StatusCode != http.StatusServiceUnavailable {
		t.Fatalf("status = %d, want 503", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_unavailable" {
		t.Fatalf("error = %q, want ai_unavailable", code)
	}
}

func TestAIHealthModelUnavailable(t *testing.T) {
	server := newAITestServer(t, true, fakeAIHealthService{
		status: aisvc.HealthStatus{Available: false, Model: "gemma3:1b"},
	})
	defer server.Close()

	response := doRequest(t, http.MethodGet, server.URL+"/api/v1/ai/health", "", aiTestToken)
	if response.StatusCode != http.StatusServiceUnavailable {
		t.Fatalf("status = %d, want 503", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_unavailable" {
		t.Fatalf("error = %q, want ai_unavailable", code)
	}
}

func TestAIHealthDisabled(t *testing.T) {
	server := newAITestServer(t, false, nil)
	defer server.Close()

	response := doRequest(t, http.MethodGet, server.URL+"/api/v1/ai/health", "", aiTestToken)
	if response.StatusCode != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_disabled" {
		t.Fatalf("error = %q, want ai_disabled", code)
	}
}

func TestAIChatDisabled(t *testing.T) {
	server := newAITestServer(t, false, nil)
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"hello"}`, aiTestToken)
	if response.StatusCode != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_disabled" {
		t.Fatalf("error = %q, want ai_disabled", code)
	}
}

type fakeAISnapshotService struct {
	snapshot aisvc.Snapshot
	err      error
	userID   string
	input    aisvc.PeriodInput
}

func (f *fakeAISnapshotService) BuildSnapshot(_ context.Context, userID string,
	input aisvc.PeriodInput) (aisvc.Snapshot, error) {
	f.userID = userID
	f.input = input
	return f.snapshot, f.err
}

func TestAISnapshotEnabled(t *testing.T) {
	service := &fakeAISnapshotService{
		snapshot: aisvc.Snapshot{
			Period: aisvc.Period{
				Type: "this_month",
				From: "2026-11-01",
				To:   "2026-11-29",
				Days: 29,
			},
			Summary: aisvc.Summary{IncomeMinor: 100000, ExpenseMinor: 40000, NetMinor: 60000},
		},
	}
	server := newAITestServer(t, true, fakeAIHealthService{}, service)
	defer server.Close()

	response := doRequest(t, http.MethodGet,
		server.URL+"/api/v1/ai/snapshot?period=this_month", "", aiTestToken)
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", response.StatusCode)
	}

	var payload aisvc.Snapshot
	if err := json.NewDecoder(response.Body).Decode(&payload); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if payload.Period.Type != "this_month" || payload.Summary.NetMinor != 60000 {
		t.Fatalf("unexpected payload: %+v", payload)
	}
	if service.userID != "00000000-0000-0000-0000-000000000001" {
		t.Fatalf("user id = %q", service.userID)
	}
	if service.input.Type != "this_month" {
		t.Fatalf("input = %+v", service.input)
	}
}

func TestAISnapshotCustomPeriodPassedThrough(t *testing.T) {
	service := &fakeAISnapshotService{snapshot: aisvc.Snapshot{}}
	server := newAITestServer(t, true, fakeAIHealthService{}, service)
	defer server.Close()

	response := doRequest(t, http.MethodGet,
		server.URL+"/api/v1/ai/snapshot?period=custom&from=2026-01-01&to=2026-01-31",
		"", aiTestToken)
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", response.StatusCode)
	}
	if service.input.Type != "custom" || service.input.From != "2026-01-01" ||
		service.input.To != "2026-01-31" {
		t.Fatalf("input = %+v", service.input)
	}
}

func TestAISnapshotInvalidPeriod(t *testing.T) {
	service := &fakeAISnapshotService{err: fmt.Errorf("%w: bad", aisvc.ErrInvalidPeriod)}
	server := newAITestServer(t, true, fakeAIHealthService{}, service)
	defer server.Close()

	response := doRequest(t, http.MethodGet,
		server.URL+"/api/v1/ai/snapshot?period=nope", "", aiTestToken)
	if response.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "invalid_period" {
		t.Fatalf("error = %q, want invalid_period", code)
	}
}

func TestAISnapshotFailure(t *testing.T) {
	service := &fakeAISnapshotService{err: errors.New("database is down")}
	server := newAITestServer(t, true, fakeAIHealthService{}, service)
	defer server.Close()

	response := doRequest(t, http.MethodGet,
		server.URL+"/api/v1/ai/snapshot?period=this_month", "", aiTestToken)
	if response.StatusCode != http.StatusInternalServerError {
		t.Fatalf("status = %d, want 500", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "snapshot_failed" {
		t.Fatalf("error = %q, want snapshot_failed", code)
	}
}

func TestAISnapshotDisabled(t *testing.T) {
	server := newAITestServer(t, false, nil)
	defer server.Close()

	response := doRequest(t, http.MethodGet,
		server.URL+"/api/v1/ai/snapshot?period=this_month", "", aiTestToken)
	if response.StatusCode != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_disabled" {
		t.Fatalf("error = %q, want ai_disabled", code)
	}
}

func TestAISnapshotServiceMissing(t *testing.T) {
	server := newAITestServer(t, true, fakeAIHealthService{})
	defer server.Close()

	response := doRequest(t, http.MethodGet,
		server.URL+"/api/v1/ai/snapshot?period=this_month", "", aiTestToken)
	if response.StatusCode != http.StatusServiceUnavailable {
		t.Fatalf("status = %d, want 503", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_unavailable" {
		t.Fatalf("error = %q, want ai_unavailable", code)
	}
}

type fakeAIChatService struct {
	result          aisvc.ChatResult
	err             error
	timeout         time.Duration
	userID          string
	message         string
	period          string
	analysis        aisvc.AnalysisResult
	analysisErr     error
	analysisTimeout time.Duration
	analysisUserID  string
	analysisPeriod  string
}

func (f *fakeAIChatService) Chat(_ context.Context, userID, message, period string) (aisvc.ChatResult, error) {
	f.userID = userID
	f.message = message
	f.period = period
	return f.result, f.err
}

func (f *fakeAIChatService) Analysis(_ context.Context, userID, period string) (aisvc.AnalysisResult, error) {
	f.analysisUserID = userID
	f.analysisPeriod = period
	return f.analysis, f.analysisErr
}

func (f *fakeAIChatService) Timeout() time.Duration {
	if f.timeout <= 0 {
		return time.Second
	}
	return f.timeout
}

func (f *fakeAIChatService) AnalysisTimeout() time.Duration {
	if f.analysisTimeout <= 0 {
		return f.Timeout()
	}
	return f.analysisTimeout
}

func TestAIChatRequiresAuth(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, &fakeAIChatService{})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"hello"}`, "")
	defer response.Body.Close()

	if response.StatusCode != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", response.StatusCode)
	}
}

func TestAIChatValid(t *testing.T) {
	chat := &fakeAIChatService{result: aisvc.ChatResult{
		Answer:    "Вы потратили 400 ₽.",
		Model:     "gemma3:1b",
		LatencyMS: 42,
		Period:    "last_month",
		Fallback:  false,
	}}
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, chat)
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"Сколько я потратил?","period":"last_month"}`, aiTestToken)
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", response.StatusCode)
	}
	var payload aisvc.ChatResult
	if err := json.NewDecoder(response.Body).Decode(&payload); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if payload.Answer != "Вы потратили 400 ₽." || payload.Period != "last_month" ||
		payload.Fallback || payload.LatencyMS != 42 {
		t.Fatalf("unexpected payload: %+v", payload)
	}
	if chat.userID != "00000000-0000-0000-0000-000000000001" ||
		chat.message != "Сколько я потратил?" || chat.period != "last_month" {
		t.Fatalf("unexpected call: user=%q message=%q period=%q",
			chat.userID, chat.message, chat.period)
	}
}

func TestAIChatDefaultPeriod(t *testing.T) {
	chat := &fakeAIChatService{result: aisvc.ChatResult{Answer: "ok", Period: "this_month"}}
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, chat)
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"hello"}`, aiTestToken)
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", response.StatusCode)
	}
	if chat.period != "this_month" {
		t.Fatalf("period = %q, want this_month", chat.period)
	}
}

func TestAIChatEmptyMessage(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, &fakeAIChatService{})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"   "}`, aiTestToken)
	if response.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "bad_request" {
		t.Fatalf("error = %q, want bad_request", code)
	}
}

func TestAIChatTooLongMessage(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, &fakeAIChatService{})
	defer server.Close()

	message := strings.Repeat("а", aisvc.MaxChatMessageRunes+1)
	body := fmt.Sprintf(`{"message":%q}`, message)
	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat", body, aiTestToken)
	if response.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "bad_request" {
		t.Fatalf("error = %q, want bad_request", code)
	}
}

func TestAIChatInvalidPeriod(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, &fakeAIChatService{})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"hello","period":"custom"}`, aiTestToken)
	if response.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "bad_request" {
		t.Fatalf("error = %q, want bad_request", code)
	}
}

func TestAIChatBusy(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil,
		&fakeAIChatService{err: aisvc.ErrBusy})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"hello"}`, aiTestToken)
	if response.StatusCode != http.StatusTooManyRequests {
		t.Fatalf("status = %d, want 429", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_busy" {
		t.Fatalf("error = %q, want ai_busy", code)
	}
}

func TestAIChatUnavailable(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil,
		&fakeAIChatService{err: aisvc.ErrUnavailable})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"hello"}`, aiTestToken)
	if response.StatusCode != http.StatusServiceUnavailable {
		t.Fatalf("status = %d, want 503", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_unavailable" {
		t.Fatalf("error = %q, want ai_unavailable", code)
	}
}

func TestAIChatTimeout(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil,
		&fakeAIChatService{err: aisvc.ErrTimeout})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"hello"}`, aiTestToken)
	if response.StatusCode != http.StatusGatewayTimeout {
		t.Fatalf("status = %d, want 504", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_timeout" {
		t.Fatalf("error = %q, want ai_timeout", code)
	}
}

func TestAIChatFallback(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil,
		&fakeAIChatService{result: aisvc.ChatResult{
			Answer:   "ИИ временно недоступен. Вот ваши цифры...",
			Model:    "gemma3:1b",
			Period:   "this_month",
			Fallback: true,
		}})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/chat",
		`{"message":"hello"}`, aiTestToken)
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", response.StatusCode)
	}
	var payload aisvc.ChatResult
	if err := json.NewDecoder(response.Body).Decode(&payload); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if !payload.Fallback {
		t.Fatalf("fallback = false, want true")
	}
}

func TestAIAnalysisRequiresAuth(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, &fakeAIChatService{})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/analysis", `{}`, "")
	defer response.Body.Close()

	if response.StatusCode != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", response.StatusCode)
	}
}

func TestAIAnalysisDefaultPeriod(t *testing.T) {
	chat := &fakeAIChatService{analysis: aisvc.AnalysisResult{
		Analysis:  "Анализ расходов",
		Model:     "gemma3:1b",
		LatencyMS: 150000,
		Period:    "last_3_months",
		Fallback:  false,
	}}
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, chat)
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/analysis", `{}`, aiTestToken)
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", response.StatusCode)
	}
	var payload aisvc.AnalysisResult
	if err := json.NewDecoder(response.Body).Decode(&payload); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if payload.Analysis != "Анализ расходов" || payload.Period != "last_3_months" || payload.Fallback {
		t.Fatalf("unexpected payload: %+v", payload)
	}
	if chat.analysisPeriod != "last_3_months" ||
		chat.analysisUserID != "00000000-0000-0000-0000-000000000001" {
		t.Fatalf("unexpected call: user=%q period=%q", chat.analysisUserID, chat.analysisPeriod)
	}
}

func TestAIAnalysisInvalidPeriod(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil, &fakeAIChatService{})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/analysis",
		`{"period":"custom"}`, aiTestToken)
	if response.StatusCode != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "bad_request" {
		t.Fatalf("error = %q, want bad_request", code)
	}
}

func TestAIAnalysisFallback(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil,
		&fakeAIChatService{analysis: aisvc.AnalysisResult{
			Analysis: "ИИ временно недоступен. Вот анализ...",
			Model:    "gemma3:1b",
			Period:   "last_3_months",
			Fallback: true,
			Reason:   "timeout",
		}})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/analysis", `{}`, aiTestToken)
	defer response.Body.Close()

	if response.StatusCode != http.StatusOK {
		t.Fatalf("status = %d, want 200", response.StatusCode)
	}
	var payload aisvc.AnalysisResult
	if err := json.NewDecoder(response.Body).Decode(&payload); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if !payload.Fallback || payload.Reason != "timeout" {
		t.Fatalf("unexpected payload: %+v", payload)
	}
}

func TestAIAnalysisBusy(t *testing.T) {
	server := newAITestServerWithServices(t, true, fakeAIHealthService{}, nil,
		&fakeAIChatService{analysisErr: aisvc.ErrBusy})
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/ai/analysis", `{}`, aiTestToken)
	if response.StatusCode != http.StatusTooManyRequests {
		t.Fatalf("status = %d, want 429", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "ai_busy" {
		t.Fatalf("error = %q, want ai_busy", code)
	}
}
