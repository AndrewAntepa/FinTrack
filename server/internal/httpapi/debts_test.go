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

	"github.com/andrew/fintrack/server/internal/debts"
	"github.com/andrew/fintrack/server/internal/transactions"
)

type fakeDebtsService struct {
	list             []debts.Debt
	listErr          error
	get              debts.Debt
	getErr           error
	create           debts.Debt
	createErr        error
	patch            debts.Debt
	patchErr         error
	deleteErr        error
	repayments       []debts.Repayment
	repaymentsErr    error
	repaymentResult  debts.RepaymentResult
	repaymentCreated bool
	repaymentErr     error
}

func newFakeDebtsService() *fakeDebtsService {
	return &fakeDebtsService{}
}

func (f *fakeDebtsService) List(context.Context, string, string) ([]debts.Debt, error) {
	return f.list, f.listErr
}

func (f *fakeDebtsService) Get(context.Context, string, string) (debts.Debt, error) {
	return f.get, f.getErr
}

func (f *fakeDebtsService) Create(context.Context, string, debts.CreateInput) (debts.Debt, error) {
	return f.create, f.createErr
}

func (f *fakeDebtsService) Patch(context.Context, string, string, debts.PatchInput) (debts.Debt, error) {
	return f.patch, f.patchErr
}

func (f *fakeDebtsService) Delete(context.Context, string, string) error {
	return f.deleteErr
}

func (f *fakeDebtsService) ListRepayments(context.Context, string, string) ([]debts.Repayment, error) {
	return f.repayments, f.repaymentsErr
}

func (f *fakeDebtsService) CreateRepayment(context.Context, string, string, debts.RepaymentInput) (debts.RepaymentResult, bool, error) {
	return f.repaymentResult, f.repaymentCreated, f.repaymentErr
}

func testDebtsHandler(service DebtsService) *DebtsHandler {
	return NewDebtsHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeDebtsError(t *testing.T, recorder *httptest.ResponseRecorder) debtsErrorResponse {
	t.Helper()
	var payload debtsErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestDebtsPatchDirectionRejected(t *testing.T) {
	handler := testDebtsHandler(&fakeDebtsService{})

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/debts/00000000-0000-4000-8000-000000000001",
		strings.NewReader(`{"direction":"i_owe"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
}

func TestDebtsOverpayment(t *testing.T) {
	service := &fakeDebtsService{repaymentErr: debts.ErrOverpayment}
	handler := testDebtsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/debts/00000000-0000-4000-8000-000000000001/repayments",
		strings.NewReader(`{"account_id":"00000000-0000-4000-8000-000000000002","amount_minor":1000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000003"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.CreateRepayment(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeDebtsError(t, recorder); body.Error != "overpayment" {
		t.Fatalf("error = %q, want overpayment", body.Error)
	}
}

func TestDebtsHasRepayments(t *testing.T) {
	service := &fakeDebtsService{deleteErr: debts.ErrHasRepayments}
	handler := testDebtsHandler(service)

	request := httptest.NewRequest(
		http.MethodDelete,
		"/api/v1/debts/00000000-0000-4000-8000-000000000001",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Delete(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeDebtsError(t, recorder); body.Error != "has_repayments" {
		t.Fatalf("error = %q, want has_repayments", body.Error)
	}
}

func TestDebtsCrossUserNotFound(t *testing.T) {
	service := &fakeDebtsService{getErr: debts.ErrNotFound}
	handler := testDebtsHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/debts/00000000-0000-4000-8000-000000000001",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Get(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
	if body := decodeDebtsError(t, recorder); body.Error != "not_found" {
		t.Fatalf("error = %q, want not_found", body.Error)
	}
}

func TestDebtsRepaymentResponse(t *testing.T) {
	now := time.Now().UTC()
	service := &fakeDebtsService{
		repaymentResult: debts.RepaymentResult{
			Debt: debts.Debt{ID: "debt", RemainingAmountMinor: 7000, CreatedAt: now, UpdatedAt: now, Revision: 2},
			Repayment: debts.Repayment{
				ID:          "repayment",
				DebtID:      "debt",
				AccountID:   "account",
				AmountMinor: 3000,
				OccurredOn:  "2026-11-22",
				CreatedAt:   now,
			},
			Tx: transactions.Transaction{ID: "tx", Type: "debt_repayment", Category: "debt"},
		},
		repaymentCreated: true,
	}
	handler := testDebtsHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/debts/debt/repayments",
		strings.NewReader(`{"account_id":"account","amount_minor":3000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000003"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.CreateRepayment(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response debts.RepaymentResult
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.Debt.ID != "debt" || response.Repayment.ID != "repayment" || response.Tx.ID != "tx" {
		t.Fatalf("unexpected response: %+v", response)
	}
}
