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

type stubPinger struct {
	err error
}

func (s stubPinger) Ping(_ context.Context) error {
	return s.err
}

func testHandler(pinger Pinger) *HealthHandler {
	logger := slog.New(slog.NewTextHandler(io.Discard, nil))
	return NewHealthHandler(pinger, logger, time.Second)
}

func decodeBody(t *testing.T, recorder *httptest.ResponseRecorder) map[string]string {
	t.Helper()
	var body map[string]string
	if err := json.Unmarshal(recorder.Body.Bytes(), &body); err != nil {
		t.Fatalf("decode response: %v; body=%q", err, recorder.Body.String())
	}
	return body
}

func TestHealthzAlwaysOK(t *testing.T) {
	handler := testHandler(stubPinger{err: errors.New("database is down")})

	request := httptest.NewRequest(http.MethodGet, "/healthz", nil)
	recorder := httptest.NewRecorder()
	handler.Healthz(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
	if body := decodeBody(t, recorder); body["status"] != "ok" {
		t.Fatalf("body = %+v, want status=ok", body)
	}
	if contentType := recorder.Header().Get("Content-Type"); contentType == "" {
		t.Fatal("Content-Type is empty")
	}
}

func TestHealthzWorksWithoutDatabase(t *testing.T) {
	handler := testHandler(nil)

	request := httptest.NewRequest(http.MethodGet, "/healthz", nil)
	recorder := httptest.NewRecorder()
	handler.Healthz(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
}

func TestReadyzOK(t *testing.T) {
	handler := testHandler(stubPinger{})

	request := httptest.NewRequest(http.MethodGet, "/readyz", nil)
	recorder := httptest.NewRecorder()
	handler.Readyz(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
	if body := decodeBody(t, recorder); body["status"] != "ok" {
		t.Fatalf("body = %+v, want status=ok", body)
	}
}

func TestReadyzUnavailable(t *testing.T) {
	handler := testHandler(stubPinger{err: errors.New("connection refused")})

	request := httptest.NewRequest(http.MethodGet, "/readyz", nil)
	recorder := httptest.NewRecorder()
	handler.Readyz(recorder, request)

	if recorder.Code != http.StatusServiceUnavailable {
		t.Fatalf("status = %d, want 503", recorder.Code)
	}
	body := decodeBody(t, recorder)
	if body["status"] != "unavailable" {
		t.Fatalf("body = %+v, want status=unavailable", body)
	}
	if body["reason"] == "" {
		t.Fatal("reason is empty")
	}
}

func TestReadyzWithoutDatabase(t *testing.T) {
	handler := testHandler(nil)

	request := httptest.NewRequest(http.MethodGet, "/readyz", nil)
	recorder := httptest.NewRecorder()
	handler.Readyz(recorder, request)

	if recorder.Code != http.StatusServiceUnavailable {
		t.Fatalf("status = %d, want 503", recorder.Code)
	}
}
