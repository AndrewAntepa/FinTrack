package ai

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
)

type stubSnapshotBuilder struct {
	snapshot Snapshot
	err      error
}

func (s stubSnapshotBuilder) BuildSnapshot(_ context.Context, _ string, input PeriodInput) (Snapshot, error) {
	snapshot := s.snapshot
	if input.Type != "" {
		snapshot.Period.Type = input.Type
	}
	return snapshot, s.err
}

type stubChatClient struct{}

func (stubChatClient) Model() string {
	return "gemma3:1b"
}

func (stubChatClient) ChatNonBlocking(context.Context, []ChatMessage, ChatOptions) (ChatResponse, error) {
	return ChatResponse{Message: ChatMessage{Role: "assistant", Content: "ok"}}, nil
}

func testSnapshot() Snapshot {
	return Snapshot{
		Period: Period{Type: "this_month", From: "2026-11-01", To: "2026-11-29", Days: 29},
		Summary: Summary{
			IncomeMinor:  100000,
			ExpenseMinor: 40000,
			NetMinor:     60000,
		},
		Categories: []CategorySnapshot{
			{Category: "Food", ExpenseMinor: 30000},
		},
	}
}

func discardLogger() *slog.Logger {
	return slog.New(slog.NewTextHandler(io.Discard, nil))
}

func TestChatServiceSuccess(t *testing.T) {
	var received chatRequest
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/api/chat" {
			t.Errorf("path = %s, want /api/chat", r.URL.Path)
		}
		if err := json.NewDecoder(r.Body).Decode(&received); err != nil {
			t.Errorf("decode request: %v", err)
			w.WriteHeader(http.StatusBadRequest)
			return
		}
		_, _ = io.WriteString(w,
			`{"model":"gemma3:1b","message":{"role":"assistant","content":"Вы потратили 400 ₽."},"done":true}`)
	}))
	defer server.Close()

	client := NewClient(Options{
		BaseURL:        server.URL,
		Model:          "gemma3:1b",
		Timeout:        2 * time.Second,
		MaxConcurrency: 1,
	}, discardLogger())
	service := NewChatService(client, stubSnapshotBuilder{snapshot: testSnapshot()}, 2*time.Second)

	result, err := service.Chat(context.Background(), "user-1", "Сколько я потратил?", "this_month")
	if err != nil {
		t.Fatalf("Chat() error = %v", err)
	}
	if result.Answer != "Вы потратили 400 ₽." || result.Fallback || result.Period != "this_month" {
		t.Fatalf("unexpected result: %+v", result)
	}
	if result.Model != "gemma3:1b" || result.LatencyMS < 0 {
		t.Fatalf("unexpected metadata: %+v", result)
	}

	if len(received.Messages) != 2 {
		t.Fatalf("messages = %d, want 2", len(received.Messages))
	}
	if received.Messages[0].Role != "system" || received.Messages[1].Role != "user" {
		t.Fatalf("unexpected roles: %+v", received.Messages)
	}
	if !strings.Contains(received.Messages[1].Content, "Сколько я потратил?") ||
		!strings.Contains(received.Messages[1].Content, `"income_rub":1000.00`) {
		t.Fatalf("user message does not contain snapshot/question: %s", received.Messages[1].Content)
	}
	if received.Options.NumCtx != 2048 || received.Options.NumPredict != 64 {
		t.Fatalf("unexpected options: %+v", received.Options)
	}
}

func TestChatServiceFallsBackOnTimeout(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		time.Sleep(200 * time.Millisecond)
		_, _ = io.WriteString(w,
			`{"model":"gemma3:1b","message":{"role":"assistant","content":"late"},"done":true}`)
	}))
	defer server.Close()

	client := NewClient(Options{
		BaseURL:        server.URL,
		Model:          "gemma3:1b",
		Timeout:        20 * time.Millisecond,
		MaxConcurrency: 1,
	}, discardLogger())
	service := NewChatService(client, stubSnapshotBuilder{snapshot: testSnapshot()}, 2*time.Second)

	result, err := service.Chat(context.Background(), "user-1", "Сколько я потратил?", "this_month")
	if err != nil {
		t.Fatalf("Chat() error = %v", err)
	}
	if !result.Fallback {
		t.Fatalf("fallback = false, want true: %+v", result)
	}
	for _, expected := range []string{"ИИ временно недоступен", "1000.00", "400.00", "600.00", "Рекомендация"} {
		if !strings.Contains(result.Answer, expected) {
			t.Fatalf("fallback answer %q does not contain %q", result.Answer, expected)
		}
	}
	if result.Period != "this_month" {
		t.Fatalf("period = %q, want this_month", result.Period)
	}
	if result.Reason != "timeout" {
		t.Fatalf("reason = %q, want timeout", result.Reason)
	}
}

func TestChatServiceFallsBackOnEmptyAnswer(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = io.WriteString(w,
			`{"model":"gemma3:1b","message":{"role":"assistant","content":""},"done":true}`)
	}))
	defer server.Close()

	client := NewClient(Options{
		BaseURL:        server.URL,
		Model:          "gemma3:1b",
		Timeout:        2 * time.Second,
		MaxConcurrency: 1,
	}, discardLogger())
	service := NewChatService(client, stubSnapshotBuilder{snapshot: testSnapshot()}, 2*time.Second)

	result, err := service.Chat(context.Background(), "user-1", "hi", "")
	if err != nil {
		t.Fatalf("Chat() error = %v", err)
	}
	if !result.Fallback || !strings.Contains(result.Answer, "ИИ временно недоступен") {
		t.Fatalf("unexpected result: %+v", result)
	}
	if result.Reason != "empty_answer" {
		t.Fatalf("reason = %q, want empty_answer", result.Reason)
	}
	if result.Period != "this_month" {
		t.Fatalf("period = %q, want this_month", result.Period)
	}
}

func TestAnalysisServiceSuccess(t *testing.T) {
	var received chatRequest
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if err := json.NewDecoder(r.Body).Decode(&received); err != nil {
			t.Errorf("decode request: %v", err)
			w.WriteHeader(http.StatusBadRequest)
			return
		}
		_, _ = io.WriteString(w,
			`{"model":"gemma3:1b","message":{"role":"assistant","content":"Полный анализ расходов."},"done":true}`)
	}))
	defer server.Close()

	client := NewClient(Options{
		BaseURL:        server.URL,
		Model:          "gemma3:1b",
		Timeout:        2 * time.Second,
		MaxConcurrency: 1,
	}, discardLogger())
	service := NewChatService(client, stubSnapshotBuilder{snapshot: testSnapshot()},
		2*time.Second, 2*time.Second)

	result, err := service.Analysis(context.Background(), "user-1", "last_3_months")
	if err != nil {
		t.Fatalf("Analysis() error = %v", err)
	}
	if result.Analysis != "Полный анализ расходов." || result.Fallback ||
		result.Period != "last_3_months" {
		t.Fatalf("unexpected result: %+v", result)
	}
	if received.Options.NumCtx != 2048 || received.Options.NumPredict != 260 {
		t.Fatalf("unexpected options: %+v", received.Options)
	}
	if len(received.Messages) != 2 || received.Messages[0].Role != "system" ||
		!strings.Contains(received.Messages[0].Content, "финансовый аналитик FinTrack") {
		t.Fatalf("unexpected messages: %+v", received.Messages)
	}
	if !strings.Contains(received.Messages[1].Content, "Проанализируй мои расходы") ||
		!strings.Contains(received.Messages[1].Content, `"income_rub":1000.00`) {
		t.Fatalf("unexpected analysis user message: %s", received.Messages[1].Content)
	}
}

func TestAnalysisServiceFallsBackOnTimeout(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		time.Sleep(200 * time.Millisecond)
		_, _ = io.WriteString(w,
			`{"model":"gemma3:1b","message":{"role":"assistant","content":"late"},"done":true}`)
	}))
	defer server.Close()

	client := NewClient(Options{
		BaseURL:        server.URL,
		Model:          "gemma3:1b",
		Timeout:        20 * time.Millisecond,
		MaxConcurrency: 1,
	}, discardLogger())
	service := NewChatService(client, stubSnapshotBuilder{snapshot: testSnapshot()},
		2*time.Second, 2*time.Second)

	result, err := service.Analysis(context.Background(), "user-1", "")
	if err != nil {
		t.Fatalf("Analysis() error = %v", err)
	}
	if !result.Fallback || result.Reason != "timeout" {
		t.Fatalf("unexpected fallback result: %+v", result)
	}
	for _, expected := range []string{"ИИ временно недоступен", "Рекомендация", "Готовые выводы", "1000.00"} {
		if !strings.Contains(result.Analysis, expected) {
			t.Fatalf("analysis %q does not contain %q", result.Analysis, expected)
		}
	}
	if result.Period != "last_3_months" {
		t.Fatalf("period = %q, want last_3_months", result.Period)
	}
}

func TestBuildAnalysisMessages(t *testing.T) {
	messages := BuildAnalysisMessages([]byte(`{"income_rub":1000.00}`))
	if len(messages) != 2 {
		t.Fatalf("messages = %d, want 2", len(messages))
	}
	if messages[0].Role != "system" ||
		!strings.Contains(messages[0].Content, "финансовый аналитик FinTrack") {
		t.Fatalf("unexpected system message: %+v", messages[0])
	}
	if messages[1].Role != "user" ||
		!strings.Contains(messages[1].Content, `"income_rub":1000.00`) ||
		!strings.Contains(messages[1].Content, "Проанализируй мои расходы") {
		t.Fatalf("unexpected user message: %+v", messages[1])
	}
}

func TestChatServiceRejectsInvalidInput(t *testing.T) {
	service := NewChatService(stubChatClient{}, stubSnapshotBuilder{snapshot: testSnapshot()}, time.Second)

	if _, err := service.Chat(context.Background(), "user", "   ", "this_month"); err == nil {
		t.Fatal("empty message accepted")
	}
	if _, err := service.Chat(context.Background(), "user",
		strings.Repeat("а", MaxChatMessageRunes+1), "this_month"); err == nil {
		t.Fatal("too long message accepted")
	}
	if _, err := service.Chat(context.Background(), "user", "hi", "custom"); err == nil {
		t.Fatal("custom period accepted")
	}
}

func TestBuildMessages(t *testing.T) {
	messages := BuildMessages([]byte(`{"income_rub":1000.00,"insights":["Расходы на Еду выросли на 30%"]}`), "Сколько я потратил?")
	if len(messages) != 2 {
		t.Fatalf("messages = %d, want 2", len(messages))
	}
	if messages[0].Role != "system" || !strings.Contains(messages[0].Content, "финансовый аналитик FinTrack") {
		t.Fatalf("unexpected system message: %+v", messages[0])
	}
	if messages[1].Role != "user" ||
		!strings.Contains(messages[1].Content, `"income_rub":1000.00`) ||
		!strings.Contains(messages[1].Content, "Готовые выводы") ||
		!strings.Contains(messages[1].Content, "Расходы на Еду выросли на 30%") ||
		!strings.Contains(messages[1].Content, "Сколько я потратил?") {
		t.Fatalf("unexpected user message: %+v", messages[1])
	}
}

func TestIsValidChatPeriod(t *testing.T) {
	for _, period := range []string{"this_month", "last_month", "last_3_months", "last_6_months", "year"} {
		if !IsValidChatPeriod(period) {
			t.Fatalf("period %q rejected", period)
		}
	}
	for _, period := range []string{"", "custom", "yesterday"} {
		if IsValidChatPeriod(period) {
			t.Fatalf("period %q accepted", period)
		}
	}
}
