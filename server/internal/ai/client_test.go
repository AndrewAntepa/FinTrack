package ai

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"sync"
	"testing"
	"time"
)

func newTestClient(baseURL string, timeout time.Duration, concurrency int) *Client {
	return NewClient(Options{
		BaseURL:        baseURL,
		Model:          "gemma3:1b",
		Timeout:        timeout,
		MaxConcurrency: concurrency,
	}, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func TestChatSuccessAndDefaultOptions(t *testing.T) {
	var received chatRequest

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			t.Errorf("method = %s, want POST", r.Method)
		}
		if r.URL.Path != "/api/chat" {
			t.Errorf("path = %s, want /api/chat", r.URL.Path)
		}
		if err := json.NewDecoder(r.Body).Decode(&received); err != nil {
			t.Errorf("decode request: %v", err)
			w.WriteHeader(http.StatusBadRequest)
			return
		}

		w.Header().Set("Content-Type", "application/json")
		_, _ = io.WriteString(w, `{"model":"gemma3:1b","message":{"role":"assistant","content":"ok"},"done":true,"prompt_eval_count":10,"eval_count":2}`)
	}))
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	response, err := client.Chat(context.Background(),
		[]ChatMessage{{Role: "user", Content: "Привет"}}, ChatOptions{})
	if err != nil {
		t.Fatalf("Chat() error = %v", err)
	}

	if response.Message.Content != "ok" {
		t.Fatalf("message = %q, want ok", response.Message.Content)
	}
	if response.PromptEvalCount != 10 || response.EvalCount != 2 {
		t.Fatalf("unexpected token counts: %+v", response)
	}

	if received.Model != "gemma3:1b" {
		t.Fatalf("model = %q, want gemma3:1b", received.Model)
	}
	if received.Stream {
		t.Fatal("stream = true, want false")
	}
	if len(received.Messages) != 1 || received.Messages[0].Content != "Привет" {
		t.Fatalf("unexpected messages: %+v", received.Messages)
	}
	if received.Options.NumCtx != 2048 || received.Options.NumPredict != 64 || received.Options.NumThread != 2 {
		t.Fatalf("unexpected default options: %+v", received.Options)
	}
}

func TestChatHonorsExplicitOptions(t *testing.T) {
	var received chatRequest
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_ = json.NewDecoder(r.Body).Decode(&received)
		_, _ = io.WriteString(w, `{"message":{"role":"assistant","content":"ok"},"done":true}`)
	}))
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	_, err := client.Chat(context.Background(),
		[]ChatMessage{{Role: "user", Content: "hi"}},
		ChatOptions{NumCtx: 1024, NumPredict: 64, NumThread: 1})
	if err != nil {
		t.Fatalf("Chat() error = %v", err)
	}

	if received.Options.NumCtx != 1024 || received.Options.NumPredict != 64 || received.Options.NumThread != 1 {
		t.Fatalf("options were overwritten: %+v", received.Options)
	}
}

func TestChatTimeout(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		time.Sleep(200 * time.Millisecond)
		_, _ = io.WriteString(w, `{"message":{"content":"late"},"done":true}`)
	}))
	defer server.Close()

	client := newTestClient(server.URL, 30*time.Millisecond, 1)
	_, err := client.Chat(context.Background(),
		[]ChatMessage{{Role: "user", Content: "hi"}}, ChatOptions{})
	if !errors.Is(err, ErrTimeout) {
		t.Fatalf("error = %v, want ErrTimeout", err)
	}
}

func TestChatServerError(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusInternalServerError)
		_, _ = io.WriteString(w, "boom")
	}))
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	_, err := client.Chat(context.Background(),
		[]ChatMessage{{Role: "user", Content: "hi"}}, ChatOptions{})
	if !errors.Is(err, ErrUnavailable) {
		t.Fatalf("error = %v, want ErrUnavailable", err)
	}
}

func TestChatConnectionRefused(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {}))
	baseURL := server.URL
	server.Close()

	client := newTestClient(baseURL, time.Second, 1)
	_, err := client.Chat(context.Background(),
		[]ChatMessage{{Role: "user", Content: "hi"}}, ChatOptions{})
	if !errors.Is(err, ErrUnavailable) {
		t.Fatalf("error = %v, want ErrUnavailable", err)
	}
}

func TestChatNonBlockingReturnsBusy(t *testing.T) {
	client := newTestClient("http://127.0.0.1:1", time.Second, 1)
	client.semaphore <- struct{}{}
	defer func() { <-client.semaphore }()

	_, err := client.ChatNonBlocking(context.Background(),
		[]ChatMessage{{Role: "user", Content: "hi"}}, ChatOptions{})
	if !errors.Is(err, ErrBusy) {
		t.Fatalf("error = %v, want ErrBusy", err)
	}
}

func TestChatLimitsConcurrency(t *testing.T) {
	var mu sync.Mutex
	active := 0
	maxActive := 0

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		active++
		if active > maxActive {
			maxActive = active
		}
		mu.Unlock()

		time.Sleep(40 * time.Millisecond)

		mu.Lock()
		active--
		mu.Unlock()

		_, _ = io.WriteString(w, `{"message":{"role":"assistant","content":"ok"},"done":true}`)
	}))
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)

	var waitGroup sync.WaitGroup
	errorsCh := make(chan error, 3)
	for i := 0; i < 3; i++ {
		waitGroup.Add(1)
		go func() {
			defer waitGroup.Done()
			_, err := client.Chat(context.Background(),
				[]ChatMessage{{Role: "user", Content: "hi"}}, ChatOptions{})
			errorsCh <- err
		}()
	}
	waitGroup.Wait()
	close(errorsCh)

	for err := range errorsCh {
		if err != nil {
			t.Fatalf("Chat() error = %v", err)
		}
	}

	mu.Lock()
	defer mu.Unlock()
	if maxActive != 1 {
		t.Fatalf("max concurrent chats = %d, want 1", maxActive)
	}
}

func TestTags(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/api/tags" {
			t.Errorf("path = %s, want /api/tags", r.URL.Path)
		}
		_, _ = io.WriteString(w, `{"models":[{"name":"gemma3:1b","model":"gemma3:1b","size":815000000}]}`)
	}))
	defer server.Close()

	client := newTestClient(server.URL, 2*time.Second, 1)
	models, err := client.Tags(context.Background())
	if err != nil {
		t.Fatalf("Tags() error = %v", err)
	}
	if len(models) != 1 || models[0].Name != "gemma3:1b" || models[0].Size != 815000000 {
		t.Fatalf("unexpected models: %+v", models)
	}
}
