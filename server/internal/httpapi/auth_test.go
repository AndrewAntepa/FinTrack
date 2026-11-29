package httpapi

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/andrew/fintrack/server/internal/auth"
)

type fakeCode struct {
	expiresAt time.Time
	used      bool
}

type fakeDevice struct {
	identity auth.Identity
	revoked  bool
}

type fakeAuthService struct {
	mu      sync.Mutex
	codes   map[string]fakeCode
	devices map[string]fakeDevice
	nextID  int
}

func newFakeAuthService() *fakeAuthService {
	return &fakeAuthService{
		codes:   make(map[string]fakeCode),
		devices: make(map[string]fakeDevice),
	}
}

func (f *fakeAuthService) addCode(code string, expiresAt time.Time) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.codes[code] = fakeCode{expiresAt: expiresAt}
}

func (f *fakeAuthService) Pair(_ context.Context, code, deviceName, platform string) (auth.PairResult, error) {
	f.mu.Lock()
	defer f.mu.Unlock()

	stored, ok := f.codes[code]
	if !ok || stored.used || !stored.expiresAt.After(time.Now()) {
		return auth.PairResult{}, auth.ErrInvalidPairingCode
	}
	stored.used = true
	f.codes[code] = stored

	f.nextID++
	deviceID := fmt.Sprintf("device-%d", f.nextID)
	token := fmt.Sprintf("token-%d", f.nextID)
	identity := auth.Identity{
		UserID:     "00000000-0000-0000-0000-000000000001",
		DeviceID:   deviceID,
		DeviceName: deviceName,
		Platform:   platform,
	}
	f.devices[token] = fakeDevice{identity: identity}

	return auth.PairResult{
		DeviceID: deviceID,
		UserID:   identity.UserID,
		Token:    token,
	}, nil
}

func (f *fakeAuthService) Authenticate(_ context.Context, token string) (auth.Identity, error) {
	f.mu.Lock()
	defer f.mu.Unlock()

	device, ok := f.devices[token]
	if !ok || device.revoked {
		return auth.Identity{}, auth.ErrUnauthorized
	}
	return device.identity, nil
}

func (f *fakeAuthService) Logout(_ context.Context, deviceID string) error {
	f.mu.Lock()
	defer f.mu.Unlock()

	for token, device := range f.devices {
		if device.identity.DeviceID == deviceID {
			device.revoked = true
			f.devices[token] = device
		}
	}
	return nil
}

func newTestRouter(service AuthService) http.Handler {
	return newTestRouterWithAI(service, NewAIHandler(nil, nil, nil, false,
		slog.New(slog.NewTextHandler(io.Discard, nil))))
}

func newTestRouterWithAI(service AuthService, aiHandler *AIHandler) http.Handler {
	logger := slog.New(slog.NewTextHandler(io.Discard, nil))
	health := NewHealthHandler(stubPinger{}, logger, time.Second)
	authHandler := NewAuthHandler(service, logger)
	accountsHandler := NewAccountsHandler(newFakeAccountsService(), logger)
	transactionsHandler := NewTransactionsHandler(newFakeTransactionsService(), logger)
	transfersHandler := NewTransfersHandler(newFakeTransfersService(), logger)
	debtsHandler := NewDebtsHandler(newFakeDebtsService(), logger)
	goalsHandler := NewGoalsHandler(newFakeGoalsService(), logger)
	budgetsHandler := NewBudgetsHandler(newFakeBudgetsService(), logger)
	recurringHandler := NewRecurringHandler(newFakeRecurringService(), logger)
	favoritesHandler := NewFavoritesHandler(newFakeFavoritesService(), logger)
	classRulesHandler := NewClassRulesHandler(newFakeClassRulesService(), logger)
	categoriesHandler := NewCategoriesHandler(newFakeCategoriesService(), logger)
	syncHandler := NewSyncHandler(newFakeSyncService(), logger)
	adminHandler := NewAdminHandler(newFakeRecurringGenerator(), logger)
	return NewRouter(logger, health, authHandler, service, accountsHandler, transactionsHandler, transfersHandler, debtsHandler, goalsHandler, budgetsHandler, recurringHandler, favoritesHandler, classRulesHandler, categoriesHandler, syncHandler, adminHandler, aiHandler)
}

func doRequest(t *testing.T, method, url, body, token string) *http.Response {
	t.Helper()

	var reader io.Reader
	if body != "" {
		reader = strings.NewReader(body)
	}

	request, err := http.NewRequest(method, url, reader)
	if err != nil {
		t.Fatalf("new request: %v", err)
	}
	if body != "" {
		request.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		request.Header.Set("Authorization", "Bearer "+token)
	}

	response, err := http.DefaultClient.Do(request)
	if err != nil {
		t.Fatalf("do request: %v", err)
	}
	return response
}

func pairBody(code string) string {
	return fmt.Sprintf(`{"code":%q,"device_name":"Test device","platform":"pc"}`, code)
}

func doRequestFromIP(t *testing.T, method, url, body, token, ip string) *http.Response {
	t.Helper()

	var reader io.Reader
	if body != "" {
		reader = strings.NewReader(body)
	}
	request, err := http.NewRequest(method, url, reader)
	if err != nil {
		t.Fatalf("new request: %v", err)
	}
	if body != "" {
		request.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		request.Header.Set("Authorization", "Bearer "+token)
	}
	request.Header.Set("X-Forwarded-For", ip)

	response, err := http.DefaultClient.Do(request)
	if err != nil {
		t.Fatalf("do request: %v", err)
	}
	return response
}

func decodePairResponse(t *testing.T, response *http.Response) pairResponse {
	t.Helper()
	defer response.Body.Close()

	var payload pairResponse
	if err := json.NewDecoder(response.Body).Decode(&payload); err != nil {
		t.Fatalf("decode pair response: %v", err)
	}
	return payload
}

func decodeErrorCode(t *testing.T, response *http.Response) string {
	t.Helper()
	defer response.Body.Close()

	var payload errorResponse
	if err := json.NewDecoder(response.Body).Decode(&payload); err != nil {
		t.Fatalf("decode error response: %v", err)
	}
	return payload.Error
}

func TestAuthPairFlow(t *testing.T) {
	service := newFakeAuthService()
	service.addCode("VALID234", time.Now().Add(10*time.Minute))
	server := httptest.NewServer(newTestRouter(service))
	defer server.Close()

	pairHTTP := doRequest(t, http.MethodPost, server.URL+"/api/v1/auth/pair", pairBody("VALID234"), "")
	if pairHTTP.StatusCode != http.StatusOK {
		t.Fatalf("pair status = %d, want 200", pairHTTP.StatusCode)
	}
	pairResult := decodePairResponse(t, pairHTTP)
	if pairResult.Token == "" || pairResult.DeviceID == "" || pairResult.UserID == "" {
		t.Fatalf("incomplete pair response: %+v", pairResult)
	}

	meHTTP := doRequest(t, http.MethodGet, server.URL+"/api/v1/me", "", pairResult.Token)
	if meHTTP.StatusCode != http.StatusOK {
		t.Fatalf("me status = %d, want 200", meHTTP.StatusCode)
	}
	var me meResponse
	if err := json.NewDecoder(meHTTP.Body).Decode(&me); err != nil {
		t.Fatalf("decode me response: %v", err)
	}
	_ = meHTTP.Body.Close()
	if me.DeviceID != pairResult.DeviceID || me.UserID != pairResult.UserID {
		t.Fatalf("me response mismatch: %+v", me)
	}
	if me.DeviceName != "Test device" || me.Platform != "pc" {
		t.Fatalf("unexpected me identity: %+v", me)
	}

	logoutHTTP := doRequest(t, http.MethodPost, server.URL+"/api/v1/auth/logout", "", pairResult.Token)
	if logoutHTTP.StatusCode != http.StatusNoContent {
		t.Fatalf("logout status = %d, want 204", logoutHTTP.StatusCode)
	}
	_ = logoutHTTP.Body.Close()

	afterLogout := doRequest(t, http.MethodGet, server.URL+"/api/v1/me", "", pairResult.Token)
	if afterLogout.StatusCode != http.StatusUnauthorized {
		t.Fatalf("me after logout status = %d, want 401", afterLogout.StatusCode)
	}
	_ = afterLogout.Body.Close()
}

func TestAuthPairInvalidCode(t *testing.T) {
	server := httptest.NewServer(newTestRouter(newFakeAuthService()))
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/auth/pair", pairBody("NOPE2345"), "")
	if response.StatusCode != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "invalid_pairing_code" {
		t.Fatalf("error = %q, want invalid_pairing_code", code)
	}
}

func TestAuthPairExpiredCode(t *testing.T) {
	service := newFakeAuthService()
	service.addCode("EXPIRED2", time.Now().Add(-time.Minute))
	server := httptest.NewServer(newTestRouter(service))
	defer server.Close()

	response := doRequest(t, http.MethodPost, server.URL+"/api/v1/auth/pair", pairBody("EXPIRED2"), "")
	if response.StatusCode != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", response.StatusCode)
	}
	_ = response.Body.Close()
}

func TestAuthPairReusedCode(t *testing.T) {
	service := newFakeAuthService()
	service.addCode("ONETIME2", time.Now().Add(10*time.Minute))
	server := httptest.NewServer(newTestRouter(service))
	defer server.Close()

	first := doRequest(t, http.MethodPost, server.URL+"/api/v1/auth/pair", pairBody("ONETIME2"), "")
	if first.StatusCode != http.StatusOK {
		t.Fatalf("first pair status = %d, want 200", first.StatusCode)
	}
	_ = first.Body.Close()

	second := doRequest(t, http.MethodPost, server.URL+"/api/v1/auth/pair", pairBody("ONETIME2"), "")
	if second.StatusCode != http.StatusUnauthorized {
		t.Fatalf("second pair status = %d, want 401", second.StatusCode)
	}
	_ = second.Body.Close()
}

func TestAuthPairRateLimited(t *testing.T) {
	server := httptest.NewServer(newTestRouter(newFakeAuthService()))
	defer server.Close()

	const limitedIP = "203.0.113.10"
	for attempt := 1; attempt <= 5; attempt++ {
		response := doRequestFromIP(t, http.MethodPost,
			server.URL+"/api/v1/auth/pair", pairBody("NOPE2345"), "", limitedIP)
		if response.StatusCode != http.StatusUnauthorized {
			t.Fatalf("attempt %d status = %d, want 401", attempt, response.StatusCode)
		}
		_ = response.Body.Close()
	}

	blocked := doRequestFromIP(t, http.MethodPost,
		server.URL+"/api/v1/auth/pair", pairBody("NOPE2345"), "", limitedIP)
	if blocked.StatusCode != http.StatusTooManyRequests {
		t.Fatalf("6th status = %d, want 429", blocked.StatusCode)
	}
	if blocked.Header.Get("Retry-After") == "" {
		t.Fatal("Retry-After header is missing")
	}
	if code := decodeErrorCode(t, blocked); code != "rate_limited" {
		t.Fatalf("error = %q, want rate_limited", code)
	}

	other := doRequestFromIP(t, http.MethodPost,
		server.URL+"/api/v1/auth/pair", pairBody("NOPE2345"), "", "203.0.113.11")
	if other.StatusCode != http.StatusUnauthorized {
		t.Fatalf("other IP status = %d, want 401", other.StatusCode)
	}
	_ = other.Body.Close()
}

func TestMeWithoutToken(t *testing.T) {
	server := httptest.NewServer(newTestRouter(newFakeAuthService()))
	defer server.Close()

	response := doRequest(t, http.MethodGet, server.URL+"/api/v1/me", "", "")
	if response.StatusCode != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", response.StatusCode)
	}
	if code := decodeErrorCode(t, response); code != "unauthorized" {
		t.Fatalf("error = %q, want unauthorized", code)
	}
}

func TestUnknownAPIRouteRequiresAuth(t *testing.T) {
	server := httptest.NewServer(newTestRouter(newFakeAuthService()))
	defer server.Close()

	response := doRequest(t, http.MethodGet, server.URL+"/api/v1/unknown", "", "")
	if response.StatusCode != http.StatusUnauthorized {
		t.Fatalf("status = %d, want 401", response.StatusCode)
	}
	_ = response.Body.Close()
}

func TestMeWithRevokedToken(t *testing.T) {
	service := newFakeAuthService()
	service.addCode("REVOKE23", time.Now().Add(10*time.Minute))
	server := httptest.NewServer(newTestRouter(service))
	defer server.Close()

	pairHTTP := doRequest(t, http.MethodPost, server.URL+"/api/v1/auth/pair", pairBody("REVOKE23"), "")
	if pairHTTP.StatusCode != http.StatusOK {
		t.Fatalf("pair status = %d, want 200", pairHTTP.StatusCode)
	}
	pairResult := decodePairResponse(t, pairHTTP)

	logout := doRequest(t, http.MethodPost, server.URL+"/api/v1/auth/logout", "", pairResult.Token)
	if logout.StatusCode != http.StatusNoContent {
		t.Fatalf("logout status = %d, want 204", logout.StatusCode)
	}
	_ = logout.Body.Close()

	me := doRequest(t, http.MethodGet, server.URL+"/api/v1/me", "", pairResult.Token)
	if me.StatusCode != http.StatusUnauthorized {
		t.Fatalf("me status = %d, want 401", me.StatusCode)
	}
	_ = me.Body.Close()
}
