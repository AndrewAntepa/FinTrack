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

	"github.com/andrew/fintrack/server/internal/transactions"
	"github.com/andrew/fintrack/server/internal/transfers"
)

type fakeTransfersService struct {
	transferResult  transfers.TransferResult
	transferCreated bool
	transferErr     error
	creditResult    transfers.CreditCardRepaymentResult
	creditCreated   bool
	creditErr       error
}

func newFakeTransfersService() *fakeTransfersService {
	return &fakeTransfersService{}
}

func (f *fakeTransfersService) Transfer(context.Context, string, transfers.TransferInput) (transfers.TransferResult, bool, error) {
	return f.transferResult, f.transferCreated, f.transferErr
}

func (f *fakeTransfersService) CreditCardRepayment(context.Context, string, transfers.CreditCardRepaymentInput) (transfers.CreditCardRepaymentResult, bool, error) {
	return f.creditResult, f.creditCreated, f.creditErr
}

func testTransfersHandler(service TransfersService) *TransfersHandler {
	return NewTransfersHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func decodeTransfersError(t *testing.T, recorder *httptest.ResponseRecorder) transfersErrorResponse {
	t.Helper()
	var payload transfersErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func transferBody() string {
	return `{"from_account_id":"00000000-0000-4000-8000-000000000001","to_account_id":"00000000-0000-4000-8000-000000000002","amount_minor":1000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000003"}`
}

func TestTransfersUseCreditCardRepaymentEndpoint(t *testing.T) {
	service := &fakeTransfersService{transferErr: transfers.ErrUseCreditCardRepaymentEndpoint}
	handler := testTransfersHandler(service)

	request := httptest.NewRequest(http.MethodPost, "/api/v1/transfers", strings.NewReader(transferBody()))
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Transfer(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeTransfersError(t, recorder); body.Error != "use_credit_card_repayment_endpoint" {
		t.Fatalf("error = %q", body.Error)
	}
}

func TestTransfersSameAccount(t *testing.T) {
	service := &fakeTransfersService{transferErr: transfers.ErrSameAccount}
	handler := testTransfersHandler(service)

	request := httptest.NewRequest(http.MethodPost, "/api/v1/transfers", strings.NewReader(transferBody()))
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Transfer(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeTransfersError(t, recorder); body.Error != "same_account" {
		t.Fatalf("error = %q", body.Error)
	}
}

func TestTransfersAccountNotFound(t *testing.T) {
	service := &fakeTransfersService{transferErr: transfers.ErrAccountNotFound}
	handler := testTransfersHandler(service)

	request := httptest.NewRequest(http.MethodPost, "/api/v1/transfers", strings.NewReader(transferBody()))
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Transfer(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
	if body := decodeTransfersError(t, recorder); body.Error != "account_not_found" {
		t.Fatalf("error = %q", body.Error)
	}
}

func TestTransfersIdempotentStatus(t *testing.T) {
	service := &fakeTransfersService{
		transferResult: transfers.TransferResult{
			Out: transactions.Transaction{ID: "out"},
			In:  transactions.Transaction{ID: "in"},
		},
		transferCreated: false,
	}
	handler := testTransfersHandler(service)

	request := httptest.NewRequest(http.MethodPost, "/api/v1/transfers", strings.NewReader(transferBody()))
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Transfer(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
}

func TestCreditCardRepaymentOverpayment(t *testing.T) {
	service := &fakeTransfersService{creditErr: transfers.ErrOverpayment}
	handler := testTransfersHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/credit-card-repayments",
		strings.NewReader(`{"from_account_id":"00000000-0000-4000-8000-000000000001","credit_account_id":"00000000-0000-4000-8000-000000000002","amount_minor":1000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000003"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.CreditCardRepayment(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeTransfersError(t, recorder); body.Error != "overpayment" {
		t.Fatalf("error = %q", body.Error)
	}
}

func TestCreditCardRepaymentResponse(t *testing.T) {
	service := &fakeTransfersService{
		creditResult: transfers.CreditCardRepaymentResult{
			Tx: transactions.Transaction{ID: "credit-tx", Type: "credit_payment"},
		},
		creditCreated: true,
	}
	handler := testTransfersHandler(service)

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/credit-card-repayments",
		strings.NewReader(`{"from_account_id":"00000000-0000-4000-8000-000000000001","credit_account_id":"00000000-0000-4000-8000-000000000002","amount_minor":1000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000003"}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.CreditCardRepayment(recorder, request)

	if recorder.Code != http.StatusCreated {
		t.Fatalf("status = %d, want 201", recorder.Code)
	}
	var response transfers.CreditCardRepaymentResult
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	if response.Tx.ID != "credit-tx" {
		t.Fatalf("unexpected response: %+v", response)
	}
}
