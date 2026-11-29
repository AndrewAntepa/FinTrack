package sync

import (
	"context"
	"encoding/json"
	"errors"
	"testing"

	"github.com/andrew/fintrack/server/internal/accounts"
	"github.com/andrew/fintrack/server/internal/debts"
	"github.com/andrew/fintrack/server/internal/goals"
	"github.com/andrew/fintrack/server/internal/transfers"
)

func TestNormalizeEntityAndAction(t *testing.T) {
	if value := normalizeEntity(" Account "); value != "account" {
		t.Fatalf("normalizeEntity = %q", value)
	}
	for _, value := range []string{"create", "update", "delete", " UPDATE "} {
		if normalizeAction(value) == "" {
			t.Fatalf("normalizeAction(%q) returned empty", value)
		}
	}
	if normalizeAction("upsert") != "" {
		t.Fatal("normalizeAction(upsert) should be empty")
	}
}

func TestCompositeEntities(t *testing.T) {
	for _, entity := range []string{
		"transfer", "credit_payment", "debt_repayment",
		"goal_deposit", "goal_withdraw", "goal_initial", "balance_adjustment",
	} {
		if _, ok := compositeEntities[entity]; !ok {
			t.Fatalf("%q should be composite", entity)
		}
		if _, ok := entityTables[entity]; ok {
			t.Fatalf("%q should not be a simple CRUD entity", entity)
		}
	}
	for _, entity := range []string{"account", "transaction", "goal", "debt"} {
		if _, ok := compositeEntities[entity]; ok {
			t.Fatalf("%q should be simple", entity)
		}
		if _, ok := entityTables[entity]; !ok {
			t.Fatalf("%q should map to a table", entity)
		}
	}
}

func TestOnlyKeys(t *testing.T) {
	fields := map[string]json.RawMessage{
		"id":   json.RawMessage(`"x"`),
		"name": json.RawMessage(`"y"`),
	}
	if !onlyKeys(fields, "id", "name") {
		t.Fatal("expected onlyKeys to accept known keys")
	}
	if onlyKeys(fields, "id") {
		t.Fatal("expected onlyKeys to reject name")
	}
	// Account cosmetic LWW: name-only is cosmetic, sort_order is not.
	if !onlyKeys(fields, "id", "name", "description", "color") {
		t.Fatal("name-only account update should be cosmetic")
	}
	fields["sort_order"] = json.RawMessage(`1`)
	if onlyKeys(fields, "id", "name", "description", "color") {
		t.Fatal("sort_order account update should not be cosmetic")
	}
}

func TestParseHelpers(t *testing.T) {
	if value, ok := parseDateString("2026-11-23"); !ok || value != "2026-11-23" {
		t.Fatalf("parseDateString = %q, %v", value, ok)
	}
	if _, ok := parseDateString("23.11.2026"); ok {
		t.Fatal("parseDateString should reject invalid dates")
	}

	for _, value := range []string{"daily", "weekly", "monthly", "yearly"} {
		pointer := value
		if _, ok := parseFrequency(&pointer); !ok {
			t.Fatalf("parseFrequency(%q) failed", value)
		}
	}
	if _, ok := parseFrequency(nil); ok {
		t.Fatal("parseFrequency(nil) should fail")
	}

	for _, value := range []string{"necessary", "wants", "impulsive", "regular"} {
		pointer := value
		if _, ok := parseRequiredSpendingType(&pointer); !ok {
			t.Fatalf("parseRequiredSpendingType(%q) failed", value)
		}
	}
	if _, ok := parseRequiredSpendingType(nil); ok {
		t.Fatal("parseRequiredSpendingType(nil) should fail")
	}
}

func TestDecodeFields(t *testing.T) {
	fields, err := decodeFields(json.RawMessage(`{"name":"Cash"}`))
	if err != nil || len(fields) != 1 {
		t.Fatalf("decodeFields = %v, %v", fields, err)
	}
	if _, err := decodeFields(json.RawMessage(`[]`)); err == nil {
		t.Fatal("decodeFields(array) error = nil, want error")
	}
}

func TestCompositeEnvelopeValidation(t *testing.T) {
	service := &Service{}
	ctx := context.Background()
	operationID := "00000000-0000-4000-8000-000000000301"
	entities := []string{
		"transfer", "credit_payment", "debt_repayment",
		"goal_deposit", "goal_withdraw", "goal_initial", "balance_adjustment",
	}

	for _, entity := range entities {
		action := "update"
		fields := map[string]json.RawMessage{"operation_id": json.RawMessage(`"` + operationID + `"`)}
		result, err := service.applyComposite(ctx, "user", "device", PushOperation{
			OperationID: operationID,
			Entity:      entity,
			Action:      action,
		}, operationID, entity, fields)
		if err != nil {
			t.Fatalf("%s invalid action returned error: %v", entity, err)
		}
		if result.Status != statusRejected || result.Error == nil || *result.Error != "invalid_action" {
			t.Fatalf("%s status = %q error = %v, want rejected invalid_action", entity, result.Status, result.Error)
		}

		base := int64(1)
		result, err = service.applyComposite(ctx, "user", "device", PushOperation{
			OperationID:  operationID,
			Entity:       entity,
			Action:       "create",
			BaseRevision: &base,
		}, operationID, entity, fields)
		if err != nil {
			t.Fatalf("%s base revision returned error: %v", entity, err)
		}
		if result.Status != statusRejected || result.Error == nil || *result.Error != "base_revision_not_allowed" {
			t.Fatalf("%s status = %q error = %v, want rejected base_revision_not_allowed", entity, result.Status, result.Error)
		}

		mismatched := map[string]json.RawMessage{"operation_id": json.RawMessage(`"00000000-0000-4000-8000-000000000302"`)}
		result, err = service.applyComposite(ctx, "user", "device", PushOperation{
			OperationID: operationID,
			Entity:      entity,
			Action:      "create",
		}, operationID, entity, mismatched)
		if err != nil {
			t.Fatalf("%s mismatch returned error: %v", entity, err)
		}
		if result.Status != statusRejected || result.Error == nil || *result.Error != "operation_id_mismatch" {
			t.Fatalf("%s status = %q error = %v, want rejected operation_id_mismatch", entity, result.Status, result.Error)
		}
	}
}

func TestCompositeRejectionCodes(t *testing.T) {
	cases := []struct {
		err  error
		code string
	}{
		{transfers.ErrSameAccount, "same_account"},
		{transfers.ErrTransferFromCreditCard, "transfer_from_credit_card"},
		{transfers.ErrUseCreditCardRepaymentEndpoint, "use_credit_card_repayment_endpoint"},
		{transfers.ErrInsufficientFunds, "insufficient_funds"},
		{transfers.ErrOverpayment, "overpayment"},
		{transfers.ErrAccountNotFound, "account_not_found"},
		{debts.ErrOverpayment, "overpayment"},
		{debts.ErrNotFound, "not_found"},
		{goals.ErrInsufficientFunds, "insufficient_funds"},
		{goals.ErrInsufficientSaved, "insufficient_savings"},
		{goals.ErrInitialExists, "goal_initial_exists"},
		{goals.ErrNotFound, "not_found"},
		{accounts.ErrNotFound, "account_not_found"},
		{accounts.ErrLastAccount, "last_account"},
		{ErrValidation, "validation_error"},
	}

	for _, testCase := range cases {
		result, ok := compositeRejection("op", testCase.err)
		if !ok {
			t.Fatalf("compositeRejection(%v) not recognized", testCase.err)
		}
		if result.Status != statusRejected || result.Error == nil || *result.Error != testCase.code {
			t.Fatalf("compositeRejection(%v) = %q/%v, want %q", testCase.err, result.Status, result.Error, testCase.code)
		}
	}

	if _, ok := compositeRejection("op", errors.New("boom")); ok {
		t.Fatal("unknown error should not be a domain rejection")
	}
}
