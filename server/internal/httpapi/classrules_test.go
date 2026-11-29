package httpapi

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

	"github.com/andrew/fintrack/server/internal/classrules"
)

type fakeClassRulesService struct {
	list      []classrules.Rule
	listErr   error
	get       classrules.Rule
	getErr    error
	create    classrules.Rule
	createErr error
	patch     classrules.Rule
	patchErr  error
	deleteErr error
}

func newFakeClassRulesService() *fakeClassRulesService {
	return &fakeClassRulesService{}
}

func (f *fakeClassRulesService) List(context.Context, string) ([]classrules.Rule, error) {
	return f.list, f.listErr
}

func (f *fakeClassRulesService) Get(context.Context, string, string) (classrules.Rule, error) {
	return f.get, f.getErr
}

func (f *fakeClassRulesService) Create(context.Context, string, classrules.CreateInput) (classrules.Rule, error) {
	return f.create, f.createErr
}

func (f *fakeClassRulesService) Patch(context.Context, string, string, classrules.PatchInput) (classrules.Rule, error) {
	return f.patch, f.patchErr
}

func (f *fakeClassRulesService) Delete(context.Context, string, string) error {
	return f.deleteErr
}

func testClassRulesHandler(service ClassRulesService) *ClassRulesHandler {
	return NewClassRulesHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeClassRulesError(t *testing.T, recorder *httptest.ResponseRecorder) classRulesErrorResponse {
	t.Helper()
	var payload classRulesErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestClassRulesCreateResponse(t *testing.T) {
	now := time.Now().UTC()
	service := &fakeClassRulesService{
		create: classrules.Rule{
			ID:           "rule",
			Pattern:      "coffee",
			Category:     "Food",
			SpendingType: "wants",
			CreatedAt:    now,
			UpdatedAt:    now,
			Revision:     1,
		},
	}
	handler := testClassRulesHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/classification-rules",
		strings.NewReader(`{"pattern":"coffee","category":"Food","spending_type":"wants"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response classrules.Rule
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.ID != "rule" || response.SpendingType != "wants" {
		t.Fatalf("unexpected response: %+v", response)
	}
}

func TestClassRulesCrossUserNotFound(t *testing.T) {
	service := &fakeClassRulesService{getErr: classrules.ErrNotFound}
	handler := testClassRulesHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/classification-rules/00000000-0000-4000-8000-000000000001",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Get(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
	if body := decodeClassRulesError(t, recorder); body.Error != "not_found" {
		t.Fatalf("error = %q, want not_found", body.Error)
	}
}
