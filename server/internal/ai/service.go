package ai

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"strings"
	"time"
	"unicode/utf8"
)

// MaxChatMessageRunes limits user input for the chat endpoint.
const MaxChatMessageRunes = 2000

// ErrInvalidMessage is returned when the user message is empty or too long.
var ErrInvalidMessage = errors.New("invalid message")

// SnapshotBuilder is implemented by *Metrics and by test doubles.
type SnapshotBuilder interface {
	BuildSnapshot(ctx context.Context, userID string, input PeriodInput) (Snapshot, error)
}

// ChatClient is implemented by *Client and by test doubles.
type ChatClient interface {
	Model() string
	ChatNonBlocking(ctx context.Context, messages []ChatMessage, options ChatOptions) (ChatResponse, error)
}

// ChatResult is the public response of POST /ai/chat.
type ChatResult struct {
	Answer    string `json:"answer"`
	Model     string `json:"model"`
	LatencyMS int64  `json:"latency_ms"`
	Period    string `json:"period"`
	Fallback  bool   `json:"fallback"`
	Reason    string `json:"reason,omitempty"`
}

// AnalysisResult is the public response of POST /ai/analysis.
type AnalysisResult struct {
	Analysis  string `json:"analysis"`
	Model     string `json:"model"`
	LatencyMS int64  `json:"latency_ms"`
	Period    string `json:"period"`
	Fallback  bool   `json:"fallback"`
	Reason    string `json:"reason,omitempty"`
}

// ChatService builds a snapshot, asks Ollama to phrase it, and degrades to a
// deterministic answer when Ollama is unavailable.
type ChatService struct {
	client          ChatClient
	snapshots       SnapshotBuilder
	timeout         time.Duration
	analysisTimeout time.Duration
}

func NewChatService(client ChatClient, snapshots SnapshotBuilder, timeout time.Duration,
	analysisTimeouts ...time.Duration) *ChatService {
	if timeout <= 0 {
		timeout = defaultTimeout
	}
	analysisTimeout := timeout
	if len(analysisTimeouts) > 0 && analysisTimeouts[0] > 0 {
		analysisTimeout = analysisTimeouts[0]
	}
	return &ChatService{
		client:          client,
		snapshots:       snapshots,
		timeout:         timeout,
		analysisTimeout: analysisTimeout,
	}
}

// Timeout returns the overall chat timeout (used by the HTTP write deadline).
func (s *ChatService) Timeout() time.Duration {
	if s == nil || s.timeout <= 0 {
		return defaultTimeout
	}
	return s.timeout
}

// AnalysisTimeout returns the overall analysis timeout.
func (s *ChatService) AnalysisTimeout() time.Duration {
	if s == nil {
		return defaultTimeout
	}
	if s.analysisTimeout > 0 {
		return s.analysisTimeout
	}
	return s.Timeout()
}

// IsValidChatPeriod reports whether the chat endpoint accepts the period.
func IsValidChatPeriod(value string) bool {
	switch strings.TrimSpace(value) {
	case periodThisMonth, periodLastMonth, periodLast3Months, periodLast6Months, periodYear:
		return true
	default:
		return false
	}
}

func (s *ChatService) Chat(ctx context.Context, userID, message, period string) (ChatResult, error) {
	if s == nil || s.client == nil {
		return ChatResult{}, fmt.Errorf("%w: chat is not configured", ErrUnavailable)
	}
	if s.snapshots == nil {
		return ChatResult{}, fmt.Errorf("%w: metrics are not configured", ErrUnavailable)
	}

	message = strings.TrimSpace(message)
	if message == "" || utf8.RuneCountInString(message) > MaxChatMessageRunes {
		return ChatResult{}, fmt.Errorf("%w: message must be 1-%d characters",
			ErrInvalidMessage, MaxChatMessageRunes)
	}

	period = strings.TrimSpace(period)
	if period == "" {
		period = periodThisMonth
	}
	if !IsValidChatPeriod(period) {
		return ChatResult{}, fmt.Errorf("%w: unsupported period %q", ErrInvalidPeriod, period)
	}

	ctx, cancel := context.WithTimeout(ctx, s.Timeout())
	defer cancel()

	start := time.Now()
	snapshot, err := s.snapshots.BuildSnapshot(ctx, userID, PeriodInput{Type: period})
	if err != nil {
		return ChatResult{}, fmt.Errorf("build snapshot: %w", err)
	}

	snapshotJSON, err := SnapshotToJSON(snapshot)
	if err != nil {
		return ChatResult{}, fmt.Errorf("encode snapshot: %w", err)
	}

	messages := BuildMessages(snapshotJSON, message)
	response, chatErr := s.client.ChatNonBlocking(ctx,
		messages, ChatOptions{NumCtx: 2048, NumPredict: 64})
	latency := time.Since(start).Milliseconds()

	if chatErr != nil {
		if errors.Is(chatErr, ErrBusy) {
			return ChatResult{}, ErrBusy
		}
		if errors.Is(ctx.Err(), context.Canceled) {
			return ChatResult{}, ctx.Err()
		}
		reason := fallbackReason(chatErr, ctx.Err())
		slog.Default().Warn("ai chat fallback",
			"reason", reason,
			"period", snapshot.Period.Type,
			"latency_ms", latency,
			"error", chatErr,
		)
		return fallbackResult(snapshot, s.client.Model(), latency, reason), nil
	}

	answer := strings.TrimSpace(response.Message.Content)
	if answer == "" {
		reason := "empty_answer"
		slog.Default().Warn("ai chat fallback",
			"reason", reason,
			"period", snapshot.Period.Type,
			"latency_ms", latency,
		)
		return fallbackResult(snapshot, s.client.Model(), latency, reason), nil
	}

	return ChatResult{
		Answer:    answer,
		Model:     s.client.Model(),
		LatencyMS: latency,
		Period:    snapshot.Period.Type,
		Fallback:  false,
	}, nil
}

// Analysis builds a full report for the one-click analysis endpoint.
func (s *ChatService) Analysis(ctx context.Context, userID, period string) (AnalysisResult, error) {
	if s == nil || s.client == nil {
		return AnalysisResult{}, fmt.Errorf("%w: analysis is not configured", ErrUnavailable)
	}
	if s.snapshots == nil {
		return AnalysisResult{}, fmt.Errorf("%w: metrics are not configured", ErrUnavailable)
	}

	period = strings.TrimSpace(period)
	if period == "" {
		period = periodLast3Months
	}
	if !IsValidChatPeriod(period) {
		return AnalysisResult{}, fmt.Errorf("%w: unsupported period %q", ErrInvalidPeriod, period)
	}

	ctx, cancel := context.WithTimeout(ctx, s.AnalysisTimeout())
	defer cancel()

	start := time.Now()
	snapshot, err := s.snapshots.BuildSnapshot(ctx, userID, PeriodInput{Type: period})
	if err != nil {
		return AnalysisResult{}, fmt.Errorf("build snapshot: %w", err)
	}

	snapshotJSON, err := SnapshotToJSON(snapshot)
	if err != nil {
		return AnalysisResult{}, fmt.Errorf("encode snapshot: %w", err)
	}

	messages := BuildAnalysisMessages(snapshotJSON)
	response, chatErr := s.client.ChatNonBlocking(ctx,
		messages, ChatOptions{NumCtx: 2048, NumPredict: 260})
	latency := time.Since(start).Milliseconds()

	if chatErr != nil {
		if errors.Is(chatErr, ErrBusy) {
			return AnalysisResult{}, ErrBusy
		}
		if errors.Is(ctx.Err(), context.Canceled) {
			return AnalysisResult{}, ctx.Err()
		}
		reason := fallbackReason(chatErr, ctx.Err())
		slog.Default().Warn("ai analysis fallback",
			"reason", reason,
			"period", snapshot.Period.Type,
			"latency_ms", latency,
			"error", chatErr,
		)
		return analysisFallback(snapshot, s.client.Model(), latency, reason), nil
	}

	answer := strings.TrimSpace(response.Message.Content)
	if answer == "" {
		reason := "empty_answer"
		slog.Default().Warn("ai analysis fallback",
			"reason", reason,
			"period", snapshot.Period.Type,
			"latency_ms", latency,
		)
		return analysisFallback(snapshot, s.client.Model(), latency, reason), nil
	}

	return AnalysisResult{
		Analysis:  answer,
		Model:     s.client.Model(),
		LatencyMS: latency,
		Period:    snapshot.Period.Type,
		Fallback:  false,
	}, nil
}

func analysisFallback(snapshot Snapshot, model string, latency int64, reason string) AnalysisResult {
	answer := fallbackAnswer(snapshot)
	insights := buildInsights(snapshot, 5)
	if len(insights) > 0 {
		answer += "\nГотовые выводы:\n- " + strings.Join(insights, "\n- ")
	}
	return AnalysisResult{
		Analysis:  answer,
		Model:     model,
		LatencyMS: latency,
		Period:    snapshot.Period.Type,
		Fallback:  true,
		Reason:    reason,
	}
}

func fallbackReason(chatErr, contextErr error) string {
	if errors.Is(chatErr, ErrTimeout) || errors.Is(contextErr, context.DeadlineExceeded) {
		return "timeout"
	}
	if errors.Is(chatErr, ErrUnavailable) {
		return "unavailable"
	}
	return "error"
}

func fallbackResult(snapshot Snapshot, model string, latency int64, reason string) ChatResult {
	return ChatResult{
		Answer:    fallbackAnswer(snapshot),
		Model:     model,
		LatencyMS: latency,
		Period:    snapshot.Period.Type,
		Fallback:  true,
		Reason:    reason,
	}
}

func fallbackAnswer(snapshot Snapshot) string {
	var builder strings.Builder
	builder.WriteString("ИИ временно недоступен. Вот анализ ваших данных:\n")
	builder.WriteString(fmt.Sprintf(
		"1) Общий вывод: доходы %s, расходы %s, чистый поток %s; свободно %s, резерв целей %s.\n",
		formatRubles(snapshot.Summary.IncomeMinor),
		formatRubles(snapshot.Summary.ExpenseMinor),
		formatRubles(snapshot.Summary.NetMinor),
		formatRubles(snapshot.NetWorth.FreeMinor),
		formatRubles(snapshot.NetWorth.ReservedMinor),
	))

	if len(snapshot.Categories) > 0 && snapshot.Summary.ExpenseMinor > 0 {
		top := snapshot.Categories[0]
		builder.WriteString(fmt.Sprintf(
			"2) Ключевые категории: %s — %s (%.0f%% расходов).\n",
			top.Category, formatRubles(top.ExpenseMinor), top.SharePct))
	} else {
		builder.WriteString("2) Ключевые категории: данных пока мало.\n")
	}

	builder.WriteString("3) Где можно сэкономить: ")
	var overBudget *BudgetSnapshot
	for index := range snapshot.Budgets {
		budget := &snapshot.Budgets[index]
		if budget.Pct >= 80 && (overBudget == nil || budget.Pct > overBudget.Pct) {
			overBudget = budget
		}
	}
	switch {
	case overBudget != nil:
		builder.WriteString(fmt.Sprintf(
			"бюджет «%s» использован на %.0f%% (%s из %s).\n",
			overBudget.Category, overBudget.Pct,
			formatRubles(overBudget.SpentMinor), formatRubles(overBudget.LimitMinor)))
	case len(snapshot.Anomalies) > 0:
		anomaly := snapshot.Anomalies[0]
		builder.WriteString(fmt.Sprintf(
			"необычно крупная трата — %s в категории «%s».\n",
			formatRubles(anomaly.AmountMinor), anomaly.Category))
	case snapshot.Recurring.MonthlyTotalMinor > 0:
		builder.WriteString(fmt.Sprintf(
			"регулярные расходы составляют %s в месяц (%d платежей).\n",
			formatRubles(snapshot.Recurring.MonthlyTotalMinor), snapshot.Recurring.ItemsCount))
	default:
		builder.WriteString("крупных отклонений не найдено.\n")
	}

	builder.WriteString("4) Рекомендация: ")
	switch {
	case snapshot.Summary.NetMinor < 0:
		builder.WriteString("расходы превышают доходы — сократите необязательные траты.\n")
	case snapshot.Summary.SavingsRatePct < 20 && snapshot.Summary.IncomeMinor > 0:
		builder.WriteString("попробуйте откладывать 20% дохода и следить за крупнейшей категорией.\n")
	case overBudget != nil:
		builder.WriteString(fmt.Sprintf("пересмотрите бюджет «%s» и лимиты по категориям.\n",
			overBudget.Category))
	default:
		builder.WriteString("продолжайте следить за категориями и регулярными расходами.\n")
	}
	return builder.String()
}

func formatRubles(minor int64) string {
	return fmt.Sprintf("%.2f ₽", float64(minor)/100)
}
