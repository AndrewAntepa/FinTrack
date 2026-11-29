package ai

import (
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func healthServer(t *testing.T, tagsJSON, psJSON string, tagsStatus, psStatus int) *httptest.Server {
	t.Helper()

	return httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/api/tags":
			w.WriteHeader(tagsStatus)
			_, _ = io.WriteString(w, tagsJSON)
		case "/api/ps":
			w.WriteHeader(psStatus)
			_, _ = io.WriteString(w, psJSON)
		default:
			t.Errorf("unexpected path %s", r.URL.Path)
			w.WriteHeader(http.StatusNotFound)
		}
	}))
}

func TestHealthAvailableAndLoaded(t *testing.T) {
	server := healthServer(t,
		`{"models":[{"name":"gemma3:1b","model":"gemma3:1b"}]}`,
		`{"models":[{"name":"gemma3:1b","model":"gemma3:1b"}]}`,
		http.StatusOK, http.StatusOK)
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	status, err := client.Health(context.Background())
	if err != nil {
		t.Fatalf("Health() error = %v", err)
	}
	if !status.Available || !status.Loaded || status.Model != "gemma3:1b" {
		t.Fatalf("unexpected status: %+v", status)
	}
}

func TestHealthAvailableButNotLoaded(t *testing.T) {
	server := healthServer(t,
		`{"models":[{"name":"gemma3:1b","model":"gemma3:1b"}]}`,
		`{"models":[]}`,
		http.StatusOK, http.StatusOK)
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	status, err := client.Health(context.Background())
	if err != nil {
		t.Fatalf("Health() error = %v", err)
	}
	if !status.Available || status.Loaded {
		t.Fatalf("unexpected status: %+v", status)
	}
}

func TestHealthModelMissing(t *testing.T) {
	server := healthServer(t,
		`{"models":[{"name":"qwen2.5:1.5b","model":"qwen2.5:1.5b"}]}`,
		`{"models":[]}`,
		http.StatusOK, http.StatusOK)
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	status, err := client.Health(context.Background())
	if !errors.Is(err, ErrModelNotFound) {
		t.Fatalf("error = %v, want ErrModelNotFound", err)
	}
	if status.Available {
		t.Fatalf("available = true, want false: %+v", status)
	}
}

func TestHealthOllamaUnavailable(t *testing.T) {
	server := healthServer(t, "", "", http.StatusInternalServerError, http.StatusInternalServerError)
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	_, err := client.Health(context.Background())
	if !errors.Is(err, ErrUnavailable) {
		t.Fatalf("error = %v, want ErrUnavailable", err)
	}
}

func TestHealthLoadedFalseWhenPsFails(t *testing.T) {
	server := healthServer(t,
		`{"models":[{"name":"gemma3:1b","model":"gemma3:1b"}]}`,
		"",
		http.StatusOK, http.StatusInternalServerError)
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	status, err := client.Health(context.Background())
	if err != nil {
		t.Fatalf("Health() error = %v", err)
	}
	if !status.Available || status.Loaded {
		t.Fatalf("unexpected status: %+v", status)
	}
}
