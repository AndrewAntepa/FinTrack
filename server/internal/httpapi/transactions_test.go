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

	"github.com/andrew/fintrack/server/internal/transactions"
)

type fakeTransactionsService struct {
	list       []transactions.Transaction
	listErr    error
	get        transactions.Transaction
	getErr     error
	create     transactions.Transaction
	createNew  bool
	createErr  error
	patch      transactions.Transaction
	patchErr   error
	update     transactions.Transaction
	updateErr  error
	updateID   string
	updateIn   transactions.UpdateInput
	deleteErr  error
	voidResult transactions.VoidResult
	voidErr    error
}

func newFakeTransactionsService() *fakeTransactionsService {
	return &fakeTransactionsService{}
}

func (f *fakeTransactionsService) List(context.Context, string, transactions.ListFilter) ([]transactions.Transaction, error) {
	return f.list, f.listErr
}

func (f *fakeTransactionsService) Get(context.Context, string, string) (transactions.Transaction, error) {
	return f.get, f.getErr
}

func (f *fakeTransactionsService) Create(context.Context, string, transactions.CreateInput) (transactions.Transaction, bool, error) {
	return f.create, f.createNew, f.createErr
}

func (f *fakeTransactionsService) Update(_ context.Context, _, transactionID string, input transactions.UpdateInput) (transactions.Transaction, error) {
	f.updateID = transactionID
	f.updateIn = input
	return f.update, f.updateErr
}

func (f *fakeTransactionsService) PatchNote(context.Context, string, string, *string) (transactions.Transaction, error) {
	return f.patch, f.patchErr
}

func (f *fakeTransactionsService) Delete(context.Context, string, string) error {
	return f.deleteErr
}

func (f *fakeTransactionsService) Void(context.Context, string, string, string) (transactions.VoidResult, error) {
	return f.voidResult, f.voidErr
}

func testTransactionsHandler(service TransactionsService) *TransactionsHandler {
	return NewTransactionsHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeTransactionsError(t *testing.T, recorder *httptest.ResponseRecorder) transactionsErrorResponse {
	t.Helper()
	var payload transactionsErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestTransactionsCreateRejectsReadonlyFields(t *testing.T) {
	handler := testTransactionsHandler(&fakeTransactionsService{})

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/transactions",
		strings.NewReader(`{"type":"expense","amount_minor":100,"account_id":"00000000-0000-4000-8000-000000000001","category":"Food","occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000002","balance_minor":0}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeTransactionsError(t, recorder); body.Error != "readonly_field" {
		t.Fatalf("error = %q, want readonly_field", body.Error)
	}
}

func TestTransactionsPatchAcceptsFullPayload(t *testing.T) {
	service := &fakeTransactionsService{update: transactions.Transaction{
		ID:          "00000000-0000-4000-8000-000000000001",
		Type:        "income",
		AmountMinor: 2000,
		AccountID:   "00000000-0000-4000-8000-000000000002",
		Category:    "Salary",
		OccurredOn:  "2026-11-24",
	}}
	handler := testTransactionsHandler(service)

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/transactions/00000000-0000-4000-8000-000000000001",
		strings.NewReader(`{"amount_minor":2000,"category":"Salary","account_id":"00000000-0000-4000-8000-000000000002","occurred_on":"2026-11-24","type":"income","note":"updated","spending_type":"regular","base_revision":1}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", recorder.Code, recorder.Body.String())
	}
	if service.updateIn.AmountMinor == nil || *service.updateIn.AmountMinor != 2000 ||
		service.updateIn.Category == nil || *service.updateIn.Category != "Salary" ||
		service.updateIn.AccountID == nil || *service.updateIn.AccountID != "00000000-0000-4000-8000-000000000002" ||
		service.updateIn.OccurredOn == nil || *service.updateIn.OccurredOn != "2026-11-24" ||
		service.updateIn.Type == nil || *service.updateIn.Type != "income" ||
		service.updateIn.Note == nil || *service.updateIn.Note != "updated" ||
		service.updateIn.SpendingType == nil || *service.updateIn.SpendingType != "regular" ||
		service.updateIn.BaseRevision == nil || *service.updateIn.BaseRevision != 1 {
		t.Fatalf("unexpected update input: %+v", service.updateIn)
	}
}

func TestTransactionsPatchRevisionConflict(t *testing.T) {
	service := &fakeTransactionsService{updateErr: transactions.ErrRevisionConflict}
	handler := testTransactionsHandler(service)

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/transactions/00000000-0000-4000-8000-000000000001",
		strings.NewReader(`{"amount_minor":100,"base_revision":999}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusConflict {
		t.Fatalf("status = %d, want 409", recorder.Code)
	}
	if body := decodeTransactionsError(t, recorder); body.Error != "revision_conflict" {
		t.Fatalf("error = %q, want revision_conflict", body.Error)
	}
}

func TestTransactionsPatchWithoutBaseRevision(t *testing.T) {
	service := &fakeTransactionsService{update: transactions.Transaction{
		ID:          "00000000-0000-4000-8000-000000000001",
		Type:        "expense",
		AmountMinor: 100,
	}}
	handler := testTransactionsHandler(service)

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/transactions/00000000-0000-4000-8000-000000000001",
		strings.NewReader(`{"amount_minor":100}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", recorder.Code, recorder.Body.String())
	}
	if service.updateIn.BaseRevision != nil {
		t.Fatalf("base_revision = %v, want nil", service.updateIn.BaseRevision)
	}
}

func TestTransactionsPatchRejectsUnsupportedType(t *testing.T) {
	service := &fakeTransactionsService{updateErr: transactions.ErrUnsupportedType}
	handler := testTransactionsHandler(service)

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/transactions/00000000-0000-4000-8000-000000000001",
		strings.NewReader(`{"type":"transfer"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeTransactionsError(t, recorder); body.Error != "unsupported_type" {
		t.Fatalf("error = %q, want unsupported_type", body.Error)
	}
}

func TestTransactionsUnsupportedType(t *testing.T) {
	service := &fakeTransactionsService{createErr: transactions.ErrUnsupportedType}
	handler := testTransactionsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/transactions",
		strings.NewReader(`{"type":"transfer","amount_minor":100,"account_id":"00000000-0000-4000-8000-000000000001","category":"Other","occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000002"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeTransactionsError(t, recorder); body.Error != "unsupported_type" {
		t.Fatalf("error = %q, want unsupported_type", body.Error)
	}
}

func TestTransactionsAccountNotFound(t *testing.T) {
	service := &fakeTransactionsService{createErr: transactions.ErrAccountNotFound}
	handler := testTransactionsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/transactions",
		strings.NewReader(`{"type":"expense","amount_minor":100,"account_id":"00000000-0000-4000-8000-000000000001","category":"Food","occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000002"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
	if body := decodeTransactionsError(t, recorder); body.Error != "account_not_found" {
		t.Fatalf("error = %q, want account_not_found", body.Error)
	}
}

func TestTransactionsVoidResponse(t *testing.T) {
	now := time.Now().UTC()
	original := transactions.Transaction{
		ID:          "00000000-0000-4000-8000-000000000001",
		Type:        "expense",
		AmountMinor: 100,
		OccurredOn:  "2026-11-22",
		CreatedAt:   now,
		UpdatedAt:   now,
		Revision:    2,
	}
	reversal := transactions.Transaction{
		ID:          "00000000-0000-4000-8000-000000000002",
		Type:        "income",
		AmountMinor: 100,
		OccurredOn:  "2026-11-22",
		CreatedAt:   now,
		UpdatedAt:   now,
		Revision:    1,
	}
	service := &fakeTransactionsService{
		voidResult: transactions.VoidResult{
			Original:   original,
			Reversal:   reversal,
			WasCreated: true,
		},
	}
	handler := testTransactionsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/transactions/00000000-0000-4000-8000-000000000001/void",
		strings.NewReader(`{"operation_id":"00000000-0000-4000-8000-000000000003"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Void(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response voidTransactionResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode void response: %v", err)
	}
	if response.Original.ID != original.ID || response.Reversal.ID != reversal.ID {
		t.Fatalf("unexpected void response: %+v", response)
	}
}

func TestTransactionsListEmptyItemsIsArray(t *testing.T) {
	handler := testTransactionsHandler(&fakeTransactionsService{})

	request := httptest.NewRequest(http.MethodGet, "/api/v1/transactions", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.List(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
	if !strings.Contains(recorder.Body.String(), `"items":[]`) {
		t.Fatalf("body = %s, want empty items array", recorder.Body.String())
	}
}

func TestTransactionsListReturnsTransferFields(t *testing.T) {
	targetAccountID := "00000000-0000-4000-8000-000000000002"
	opGroupID := "00000000-0000-4000-8000-000000000003"
	service := &fakeTransactionsService{list: []transactions.Transaction{{
		ID:              "00000000-0000-4000-8000-000000000001",
		Type:            "transfer",
		AmountMinor:     1500,
		AccountID:       "00000000-0000-4000-8000-000000000004",
		TargetAccountID: &targetAccountID,
		OpGroupID:       &opGroupID,
		Category:        "Перевод",
		OccurredOn:      "2026-11-24",
		OperationID:     "00000000-0000-4000-8000-000000000005",
	}}}
	handler := testTransactionsHandler(service)

	request := httptest.NewRequest(http.MethodGet, "/api/v1/transactions", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.List(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
	var response struct {
		Items []map[string]any `json:"items"`
	}
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if len(response.Items) != 1 {
		t.Fatalf("items = %d, want 1", len(response.Items))
	}
	if got := response.Items[0]["target_account_id"]; got != targetAccountID {
		t.Fatalf("target_account_id = %v, want %q", got, targetAccountID)
	}
	if got := response.Items[0]["op_group_id"]; got != opGroupID {
		t.Fatalf("op_group_id = %v, want %q", got, opGroupID)
	}
}
