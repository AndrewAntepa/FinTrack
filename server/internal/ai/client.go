package ai

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net"
	"net/http"
	"strings"
	"time"
)

var (
	// ErrUnavailable means Ollama could not be reached or returned a non-2xx status.
	ErrUnavailable = errors.New("ollama unavailable")
	// ErrTimeout means the Ollama request exceeded the configured timeout.
	ErrTimeout = errors.New("ollama timeout")
	// ErrModelNotFound means Ollama is reachable but the configured model is absent.
	ErrModelNotFound = errors.New("ollama model not found")
	// ErrBusy means all concurrency slots are currently occupied.
	ErrBusy = errors.New("ollama busy")
)

const (
	defaultBaseURL        = "http://172.17.0.1:11434"
	defaultModel          = "gemma3:1b"
	defaultTimeout        = 180 * time.Second
	defaultMaxConcurrency = 1

	defaultNumCtx     = 2048
	defaultNumPredict = 64
	defaultNumThread  = 2
)

// Options configures the Ollama client.
type Options struct {
	BaseURL        string
	Model          string
	Timeout        time.Duration
	MaxConcurrency int
}

// Model is one entry from /api/tags or /api/ps.
type Model struct {
	Name       string `json:"name"`
	Model      string `json:"model"`
	Size       int64  `json:"size"`
	ModifiedAt string `json:"modified_at"`
}

// ChatMessage is one message in an Ollama chat request/response.
type ChatMessage struct {
	Role    string `json:"role"`
	Content string `json:"content"`
}

// ChatOptions controls generation. Zero values are replaced with safe defaults.
type ChatOptions struct {
	NumCtx     int `json:"num_ctx,omitempty"`
	NumPredict int `json:"num_predict,omitempty"`
	NumThread  int `json:"num_thread,omitempty"`
}

// ChatResponse is the non-streaming /api/chat response.
type ChatResponse struct {
	Model           string      `json:"model"`
	Message         ChatMessage `json:"message"`
	Done            bool        `json:"done"`
	DoneReason      string      `json:"done_reason"`
	TotalDuration   int64       `json:"total_duration"`
	PromptEvalCount int         `json:"prompt_eval_count"`
	EvalCount       int         `json:"eval_count"`
}

type tagsResponse struct {
	Models []Model `json:"models"`
}

type psResponse struct {
	Models []Model `json:"models"`
}

type chatRequest struct {
	Model    string        `json:"model"`
	Messages []ChatMessage `json:"messages"`
	Stream   bool          `json:"stream"`
	Options  ChatOptions   `json:"options"`
}

// Client is a small, concurrency-limited Ollama HTTP client.
type Client struct {
	baseURL    string
	model      string
	httpClient *http.Client
	logger     *slog.Logger
	semaphore  chan struct{}
}

// NewClient builds a client with defaults suitable for the 4 GB host.
func NewClient(options Options, logger *slog.Logger) *Client {
	baseURL := strings.TrimRight(strings.TrimSpace(options.BaseURL), "/")
	if baseURL == "" {
		baseURL = defaultBaseURL
	}

	model := strings.TrimSpace(options.Model)
	if model == "" {
		model = defaultModel
	}

	timeout := options.Timeout
	if timeout <= 0 {
		timeout = defaultTimeout
	}

	concurrency := options.MaxConcurrency
	if concurrency <= 0 {
		concurrency = defaultMaxConcurrency
	}

	if logger == nil {
		logger = slog.Default()
	}

	return &Client{
		baseURL:    baseURL,
		model:      model,
		httpClient: &http.Client{Timeout: timeout},
		logger:     logger,
		semaphore:  make(chan struct{}, concurrency),
	}
}

// Model returns the configured model name.
func (c *Client) Model() string {
	return c.model
}

// Tags returns the models installed in Ollama.
func (c *Client) Tags(ctx context.Context) ([]Model, error) {
	var payload tagsResponse
	if err := c.doJSON(ctx, http.MethodGet, "/api/tags", nil, &payload); err != nil {
		return nil, err
	}
	return payload.Models, nil
}

// Chat sends a non-streaming chat request. Only one request per configured
// concurrency slot is allowed at a time; this method waits for a free slot.
func (c *Client) Chat(ctx context.Context, messages []ChatMessage, options ChatOptions) (ChatResponse, error) {
	return c.chat(ctx, messages, options, true)
}

// ChatNonBlocking is like Chat but returns ErrBusy immediately when all slots
// are occupied. Used by the HTTP chat endpoint to map load to 429.
func (c *Client) ChatNonBlocking(ctx context.Context, messages []ChatMessage, options ChatOptions) (ChatResponse, error) {
	return c.chat(ctx, messages, options, false)
}

func (c *Client) chat(ctx context.Context, messages []ChatMessage, options ChatOptions, wait bool) (ChatResponse, error) {
	if options.NumCtx <= 0 {
		options.NumCtx = defaultNumCtx
	}
	if options.NumPredict <= 0 {
		options.NumPredict = defaultNumPredict
	}
	if options.NumThread <= 0 {
		options.NumThread = defaultNumThread
	}

	if wait {
		if err := c.acquire(ctx); err != nil {
			return ChatResponse{}, err
		}
	} else if err := c.tryAcquire(); err != nil {
		return ChatResponse{}, err
	}
	defer c.release()

	request := chatRequest{
		Model:    c.model,
		Messages: messages,
		Stream:   false,
		Options:  options,
	}

	start := time.Now()
	var response ChatResponse
	if err := c.doJSON(ctx, http.MethodPost, "/api/chat", request, &response); err != nil {
		c.logger.Warn("ollama chat failed",
			"model", c.model,
			"latency_ms", time.Since(start).Milliseconds(),
			"error", err,
		)
		return ChatResponse{}, err
	}

	c.logger.Info("ollama chat",
		"model", c.model,
		"latency_ms", time.Since(start).Milliseconds(),
		"prompt_tokens", response.PromptEvalCount,
		"eval_tokens", response.EvalCount,
	)
	return response, nil
}

func (c *Client) acquire(ctx context.Context) error {
	select {
	case c.semaphore <- struct{}{}:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (c *Client) tryAcquire() error {
	select {
	case c.semaphore <- struct{}{}:
		return nil
	default:
		return ErrBusy
	}
}

func (c *Client) release() {
	<-c.semaphore
}

func (c *Client) doJSON(ctx context.Context, method, path string, body any, out any) error {
	var reader io.Reader
	if body != nil {
		payload, err := json.Marshal(body)
		if err != nil {
			return fmt.Errorf("encode ollama request: %w", err)
		}
		reader = bytes.NewReader(payload)
	}

	request, err := http.NewRequestWithContext(ctx, method, c.baseURL+path, reader)
	if err != nil {
		return fmt.Errorf("create ollama request: %w", err)
	}
	if body != nil {
		request.Header.Set("Content-Type", "application/json")
	}
	request.Header.Set("Accept", "application/json")

	response, err := c.httpClient.Do(request)
	if err != nil {
		return classifyTransportError(err)
	}
	defer response.Body.Close()

	if response.StatusCode < http.StatusOK || response.StatusCode >= http.StatusMultipleChoices {
		_, _ = io.Copy(io.Discard, response.Body)
		return fmt.Errorf("%w: status %d", ErrUnavailable, response.StatusCode)
	}

	if out == nil {
		return nil
	}
	if err := json.NewDecoder(response.Body).Decode(out); err != nil {
		return fmt.Errorf("decode ollama response: %w", err)
	}
	return nil
}

func classifyTransportError(err error) error {
	if errors.Is(err, context.DeadlineExceeded) {
		return fmt.Errorf("%w: %v", ErrTimeout, err)
	}

	var netErr net.Error
	if errors.As(err, &netErr) && netErr.Timeout() {
		return fmt.Errorf("%w: %v", ErrTimeout, err)
	}

	if errors.Is(err, context.Canceled) {
		return err
	}
	return fmt.Errorf("%w: %v", ErrUnavailable, err)
}
