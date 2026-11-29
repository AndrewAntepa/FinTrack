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

	"github.com/andrew/fintrack/server/internal/accounts"
	"github.com/andrew/fintrack/server/internal/auth"
)

type fakeAccountsService struct {
	list           []accounts.Account
	get            accounts.Account
	getErr         error
	create         accounts.Account
	createErr      error
	patch          accounts.Account
	patchErr       error
	deleteErr      error
	adjustments    []accounts.Adjustment
	adjustmentsErr error
	adjustment     accounts.Adjustment
	adjustmentNew  bool
	adjustmentErr  error
}

func newFakeAccountsService() *fakeAccountsService {
	return &fakeAccountsService{}
}

func (f *fakeAccountsService) List(context.Context, string) ([]accounts.Account, error) {
	return f.list, nil
}

func (f *fakeAccountsService) Get(context.Context, string, string) (accounts.Account, error) {
	return f.get, f.getErr
}

func (f *fakeAccountsService) Create(context.Context, string, accounts.CreateInput) (accounts.Account, error) {
	return f.create, f.createErr
}

func (f *fakeAccountsService) Patch(context.Context, string, string, accounts.PatchInput) (accounts.Account, error) {
	return f.patch, f.patchErr
}

func (f *fakeAccountsService) Delete(context.Context, string, string) error {
	return f.deleteErr
}

func (f *fakeAccountsService) ListAdjustments(context.Context, string, string) ([]accounts.Adjustment, error) {
	return f.adjustments, f.adjustmentsErr
}

func (f *fakeAccountsService) CreateAdjustment(context.Context, string, string, accounts.AdjustmentInput) (accounts.Adjustment, bool, error) {
	return f.adjustment, f.adjustmentNew, f.adjustmentErr
}

func testAccountsHandler(service AccountsService) *AccountsHandler {
	return NewAccountsHandler(service, slog.New(slog.NewTextHandler(io.Discard, nil)))
}

func withIdentity(request *http.Request, userID string) *http.Request {
	identity := auth.Identity{
		UserID:     userID,
		DeviceID:   "device-test",
		DeviceName: "test",
		Platform:   "pc",
	}
	return request.WithContext(context.WithValue(request.Context(), identityContextKey{}, identity))
}

func decodeAccountsError(t *testing.T, recorder *httptest.ResponseRecorder) accountsErrorResponse {
	t.Helper()
	var payload accountsErrorResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &payload); err != nil {
		t.Fatalf("decode error response: %v; body=%q", err, recorder.Body.String())
	}
	return payload
}

func TestAccountsCreateRejectsBalanceMinor(t *testing.T) {
	handler := testAccountsHandler(&fakeAccountsService{})

	request := httptest.NewRequest(
		http.MethodPost,
		"/api/v1/accounts",
		strings.NewReader(`{"name":"Test","type":"cash","balance_minor":100}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Create(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeAccountsError(t, recorder); body.Error != "balance_readonly" {
		t.Fatalf("error = %q, want balance_readonly", body.Error)
	}
}

func TestAccountsPatchRejectsBalanceMinor(t *testing.T) {
	handler := testAccountsHandler(&fakeAccountsService{})

	request := httptest.NewRequest(
		http.MethodPatch,
		"/api/v1/accounts/00000000-0000-0000-0000-000000000002",
		strings.NewReader(`{"balance_minor":100}`),
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Patch(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeAccountsError(t, recorder); body.Error != "balance_readonly" {
		t.Fatalf("error = %q, want balance_readonly", body.Error)
	}
}

func TestAccountsDeleteLastAccount(t *testing.T) {
	service := &fakeAccountsService{deleteErr: accounts.ErrLastAccount}
	handler := testAccountsHandler(service)

	request := httptest.NewRequest(
		http.MethodDelete,
		"/api/v1/accounts/00000000-0000-0000-0000-000000000002",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Delete(recorder, request)

	if recorder.Code != http.StatusBadRequest {
		t.Fatalf("status = %d, want 400", recorder.Code)
	}
	if body := decodeAccountsError(t, recorder); body.Error != "last_account" {
		t.Fatalf("error = %q, want last_account", body.Error)
	}
}

func TestAccountsNotFound(t *testing.T) {
	service := &fakeAccountsService{getErr: accounts.ErrNotFound}
	handler := testAccountsHandler(service)

	request := httptest.NewRequest(
		http.MethodGet,
		"/api/v1/accounts/00000000-0000-0000-0000-000000000002",
		nil,
	)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.Get(recorder, request)

	if recorder.Code != http.StatusNotFound {
		t.Fatalf("status = %d, want 404", recorder.Code)
	}
	if body := decodeAccountsError(t, recorder); body.Error != "not_found" {
		t.Fatalf("error = %q, want not_found", body.Error)
	}
}

func TestAccountsListShape(t *testing.T) {
	now := time.Now().UTC()
	service := &fakeAccountsService{
		list: []accounts.Account{
			{
				ID:           "00000000-0000-0000-0000-000000000002",
				Name:         "Cash",
				Type:         "cash",
				BalanceMinor: 10000,
				SortOrder:    0,
				CreatedAt:    now,
				UpdatedAt:    now,
				Revision:     1,
			},
		},
	}
	handler := testAccountsHandler(service)

	request := httptest.NewRequest(http.MethodGet, "/api/v1/accounts", nil)
	request = withIdentity(request, "00000000-0000-0000-0000-000000000001")
	recorder := httptest.NewRecorder()

	handler.List(recorder, request)

	if recorder.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", recorder.Code)
	}
	var response accountsResponse
	if err := json.Unmarshal(recorder.Body.Bytes(), &response); err != nil {
		t.Fatalf("decode list response: %v", err)
	}
	if len(response.Items) != 1 || response.Items[0].BalanceMinor != 10000 {
		t.Fatalf("unexpected items: %+v", response.Items)
	}
}
