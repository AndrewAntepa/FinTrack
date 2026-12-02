package httpapi

import (
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestRouterHealthEndpoints(t *testing.T) {
	server := httptest.NewServer(newTestRouter(newFakeAuthService()))
	defer server.Close()

	for _, path := range []string{"/healthz", "/readyz"} {
		response, err := http.Get(server.URL + path)
		if err != nil {
			t.Fatalf("GET %s: %v", path, err)
		}
		_ = response.Body.Close()

		if response.StatusCode != http.StatusOK {
			t.Fatalf("GET %s status = %d, want 200", path, response.StatusCode)
		}
		if response.Header.Get("X-Request-ID") == "" {
			t.Fatalf("GET %s: X-Request-ID header is empty", path)
		}
	}
}

func TestProtectedRoutesRequireAuth(t *testing.T) {
	router := newTestRouter(newFakeAuthService())
	cases := []struct {
		method string
		path   string
	}{
		{http.MethodGet, "/api/v1/me"},
		{http.MethodGet, "/api/v1/accounts"},
		{http.MethodGet, "/api/v1/transactions"},
		{http.MethodGet, "/api/v1/categories"},
		{http.MethodPost, "/api/v1/categories"},
		{http.MethodGet, "/api/v1/sync/pull"},
		{http.MethodPost, "/api/v1/sync/push"},
		{http.MethodPost, "/api/v1/admin/run-recurring"},
		{http.MethodGet, "/api/v1/ai/health"},
		{http.MethodPost, "/api/v1/ai/analysis"},
	}
	for _, testCase := range cases {
		request := httptest.NewRequest(testCase.method, testCase.path, nil)
		recorder := httptest.NewRecorder()
		router.ServeHTTP(recorder, request)
		if recorder.Code != http.StatusUnauthorized {
			t.Fatalf("%s %s status = %d, want 401", testCase.method, testCase.path, recorder.Code)
		}
	}

	pair := httptest.NewRequest(http.MethodPost, "/api/v1/auth/pair", nil)
	pairRecorder := httptest.NewRecorder()
	router.ServeHTTP(pairRecorder, pair)
	if pairRecorder.Code == http.StatusUnauthorized {
		t.Fatal("POST /api/v1/auth/pair must stay public")
	}
}

func TestRouterNotFound(t *testing.T) {
	router := newTestRouter(newFakeAuthService())

	request := httptest.NewRequest(http.MethodGet, "/missing", nil)
	recorder := httptest.NewRecorder()
	router.ServeHTTP(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
}
