package ai

import (
	"context"
	"fmt"
	"net/http"
	"strings"
)

// HealthStatus describes the configured model on the Ollama host.
type HealthStatus struct {
	Available bool   `json:"available"`
	Model     string `json:"model"`
	Loaded    bool   `json:"loaded"`
}

// Health checks /api/tags for the configured model and /api/ps for residency.
// A missing model is reported as ErrModelNotFound. If only /api/ps fails, the
// model is still considered available with loaded=false.
func (c *Client) Health(ctx context.Context) (HealthStatus, error) {
	status := HealthStatus{Model: c.model}

	models, err := c.Tags(ctx)
	if err != nil {
		return status, err
	}

	found := false
	for _, model := range models {
		if sameModel(model.Name, c.model) || sameModel(model.Model, c.model) {
			found = true
			break
		}
	}
	if !found {
		return status, fmt.Errorf("%w: %s", ErrModelNotFound, c.model)
	}
	status.Available = true

	running, err := c.runningModels(ctx)
	if err != nil {
		c.logger.Warn("ollama ps failed", "model", c.model, "error", err)
		return status, nil
	}
	for _, model := range running {
		if sameModel(model.Name, c.model) || sameModel(model.Model, c.model) {
			status.Loaded = true
			break
		}
	}

	return status, nil
}

func (c *Client) runningModels(ctx context.Context) ([]Model, error) {
	var payload psResponse
	if err := c.doJSON(ctx, http.MethodGet, "/api/ps", nil, &payload); err != nil {
		return nil, err
	}
	return payload.Models, nil
}

func sameModel(left, right string) bool {
	a := strings.TrimSpace(left)
	b := strings.TrimSpace(right)
	if a == "" || b == "" {
		return false
	}
	if a == b {
		return true
	}
	return strings.TrimSuffix(a, ":latest") == strings.TrimSuffix(b, ":latest")
}
