package transfers

import (
	"context"
	"crypto/sha1"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/andrew/fintrack/server/internal/transactions"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

var (
	ErrSameAccount                    = errors.New("same account")
	ErrAccountNotFound                = errors.New("account not found")
	ErrTransferFromCreditCard         = errors.New("transfer from credit card")
	ErrInsufficientFunds              = errors.New("insufficient funds")
	ErrUseCreditCardRepaymentEndpoint = errors.New("use credit card repayment endpoint")
	ErrOverpayment                    = errors.New("overpayment")
	ErrInvalidCreditAccount           = errors.New("invalid credit account")
	ErrValidation                     = errors.New("validation error")
	ErrOperationConflict              = errors.New("operation conflict")
)

type TransferInput struct {
	FromAccountID string
	ToAccountID   string
	AmountMinor   int64
	OccurredOn    string
	Note          *string
	OperationID   string
	OpGroupID     *string
}

type TransferResult struct {
	Out transactions.Transaction `json:"out"`
	In  transactions.Transaction `json:"in"`
}

type CreditCardRepaymentInput struct {
	FromAccountID   string
	CreditAccountID string
	AmountMinor     int64
	OccurredOn      string
	Note            *string
	OperationID     string
	OpGroupID       *string
}

type CreditCardRepaymentResult struct {
	Tx transactions.Transaction `json:"tx"`
}

type Service struct {
	pool *pgxpool.Pool
}

func NewService(pool *pgxpool.Pool) *Service {
	return &Service{pool: pool}
}

type accountRow struct {
	ID           string
	Type         string
	BalanceMinor int64
}

type storedTransaction struct {
	Tx              transactions.Transaction
	TargetAccountID *string
	OpGroupID       *string
}

const storedTxColumns = `
	id::text,
	type,
	amount_minor,
	account_id::text,
	category,
	note,
	occurred_on,
	spending_type,
	is_recurring,
	reverses_transaction_id::text,
	operation_id::text,
	created_at,
	updated_at,
	revision,
	target_account_id::text,
	op_group_id::text
`

func scanStoredTransaction(row interface{ Scan(...any) error }, stored *storedTransaction) error {
	var occurredOn time.Time
	if err := row.Scan(
		&stored.Tx.ID,
		&stored.Tx.Type,
		&stored.Tx.AmountMinor,
		&stored.Tx.AccountID,
		&stored.Tx.Category,
		&stored.Tx.Note,
		&occurredOn,
		&stored.Tx.SpendingType,
		&stored.Tx.IsRecurring,
		&stored.Tx.ReversesTransactionID,
		&stored.Tx.OperationID,
		&stored.Tx.CreatedAt,
		&stored.Tx.UpdatedAt,
		&stored.Tx.Revision,
		&stored.TargetAccountID,
		&stored.OpGroupID,
	); err != nil {
		return err
	}
	stored.Tx.OccurredOn = occurredOn.Format("2006-01-02")
	return nil
}

func (s *Service) Transfer(ctx context.Context, userID string, input TransferInput) (TransferResult, bool, error) {
	fromID, err := normalizeUUID(input.FromAccountID, "from_account_id")
	if err != nil {
		return TransferResult{}, false, err
	}
	toID, err := normalizeUUID(input.ToAccountID, "to_account_id")
	if err != nil {
		return TransferResult{}, false, err
	}
	if fromID == toID {
		return TransferResult{}, false, ErrSameAccount
	}
	if input.AmountMinor <= 0 {
		return TransferResult{}, false, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
	}
	baseOperationID, err := normalizeUUID(input.OperationID, "operation_id")
	if err != nil {
		return TransferResult{}, false, err
	}
	occurredOn, err := normalizeDate(input.OccurredOn)
	if err != nil {
		return TransferResult{}, false, err
	}
	note := normalizeOptionalString(input.Note)
	groupID, err := normalizeGroupID(input.OpGroupID, baseOperationID)
	if err != nil {
		return TransferResult{}, false, err
	}

	outOperationID := uuidv5(baseOperationID + ":out")
	inOperationID := uuidv5(baseOperationID + ":in")

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return TransferResult{}, false, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	existing, found, err := findTransfer(ctx, tx, baseOperationID, groupID, outOperationID, inOperationID, fromID, toID)
	if err != nil {
		return TransferResult{}, false, err
	}
	if found {
		return existing, false, nil
	}

	accounts, err := lockAccounts(ctx, tx, userID, fromID, toID)
	if err != nil {
		return TransferResult{}, false, err
	}
	if len(accounts) != 2 {
		return TransferResult{}, false, ErrAccountNotFound
	}
	fromAccount := accounts[fromID]
	toAccount := accounts[toID]
	if fromAccount.Type == "credit_card" {
		return TransferResult{}, false, ErrTransferFromCreditCard
	}
	if toAccount.Type == "credit_card" {
		return TransferResult{}, false, ErrUseCreditCardRepaymentEndpoint
	}
	if fromAccount.BalanceMinor < input.AmountMinor {
		return TransferResult{}, false, ErrInsufficientFunds
	}

	// Re-check after locking accounts to serialize concurrent retries.
	existing, found, err = findTransfer(ctx, tx, baseOperationID, groupID, outOperationID, inOperationID, fromID, toID)
	if err != nil {
		return TransferResult{}, false, err
	}
	if found {
		return existing, false, nil
	}

	outRow, err := insertTransferRow(ctx, tx, userID, fromID, toID, input.AmountMinor, note, occurredOn, groupID, outOperationID)
	if err != nil {
		return TransferResult{}, false, err
	}
	inRow, err := insertTransferRow(ctx, tx, userID, toID, fromID, input.AmountMinor, note, occurredOn, groupID, inOperationID)
	if err != nil {
		return TransferResult{}, false, err
	}

	if err := updateAccountDelta(ctx, tx, userID, fromID, -input.AmountMinor); err != nil {
		return TransferResult{}, false, err
	}
	if err := updateAccountDelta(ctx, tx, userID, toID, input.AmountMinor); err != nil {
		return TransferResult{}, false, err
	}

	if err := tx.Commit(ctx); err != nil {
		return TransferResult{}, false, err
	}

	return TransferResult{
		Out: outRow.Tx,
		In:  inRow.Tx,
	}, true, nil
}

func (s *Service) CreditCardRepayment(ctx context.Context, userID string, input CreditCardRepaymentInput) (CreditCardRepaymentResult, bool, error) {
	fromID, err := normalizeUUID(input.FromAccountID, "from_account_id")
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	creditID, err := normalizeUUID(input.CreditAccountID, "credit_account_id")
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	if fromID == creditID {
		return CreditCardRepaymentResult{}, false, ErrSameAccount
	}
	if input.AmountMinor <= 0 {
		return CreditCardRepaymentResult{}, false, fmt.Errorf("%w: amount_minor must be positive", ErrValidation)
	}
	baseOperationID, err := normalizeUUID(input.OperationID, "operation_id")
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	occurredOn, err := normalizeDate(input.OccurredOn)
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	note := normalizeOptionalString(input.Note)
	groupID, err := normalizeGroupID(input.OpGroupID, baseOperationID)
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}

	derivedOperationID := uuidv5(baseOperationID + ":credit_payment")

	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	defer func() {
		_ = tx.Rollback(ctx)
	}()

	existing, found, err := findCreditPayment(ctx, tx, baseOperationID, groupID, derivedOperationID, fromID, creditID)
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	if found {
		return existing, false, nil
	}

	accounts, err := lockAccounts(ctx, tx, userID, fromID, creditID)
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	if len(accounts) != 2 {
		return CreditCardRepaymentResult{}, false, ErrAccountNotFound
	}
	fromAccount := accounts[fromID]
	creditAccount := accounts[creditID]
	if fromAccount.Type == "credit_card" {
		return CreditCardRepaymentResult{}, false, ErrTransferFromCreditCard
	}
	if creditAccount.Type != "credit_card" {
		return CreditCardRepaymentResult{}, false, ErrInvalidCreditAccount
	}
	if input.AmountMinor > creditAccount.BalanceMinor {
		return CreditCardRepaymentResult{}, false, ErrOverpayment
	}
	if fromAccount.BalanceMinor < input.AmountMinor {
		return CreditCardRepaymentResult{}, false, ErrInsufficientFunds
	}

	// Re-check after locking accounts to serialize concurrent retries.
	existing, found, err = findCreditPayment(ctx, tx, baseOperationID, groupID, derivedOperationID, fromID, creditID)
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	if found {
		return existing, false, nil
	}

	row, err := insertCreditPaymentRow(
		ctx, tx, userID, fromID, creditID, input.AmountMinor,
		note, occurredOn, groupID, derivedOperationID,
	)
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}

	if err := updateAccountDelta(ctx, tx, userID, fromID, -input.AmountMinor); err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	if err := updateAccountDelta(ctx, tx, userID, creditID, -input.AmountMinor); err != nil {
		return CreditCardRepaymentResult{}, false, err
	}

	if err := tx.Commit(ctx); err != nil {
		return CreditCardRepaymentResult{}, false, err
	}

	return CreditCardRepaymentResult{Tx: row.Tx}, true, nil
}

func lockAccounts(ctx context.Context, tx pgx.Tx, userID, firstID, secondID string) (map[string]accountRow, error) {
	rows, err := tx.Query(ctx, `
		SELECT id::text, type, balance_minor
		FROM accounts
		WHERE user_id = $1::uuid
		  AND deleted_at IS NULL
		  AND id IN ($2::uuid, $3::uuid)
		FOR UPDATE
	`, userID, firstID, secondID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	accounts := make(map[string]accountRow, 2)
	for rows.Next() {
		var account accountRow
		if err := rows.Scan(&account.ID, &account.Type, &account.BalanceMinor); err != nil {
			return nil, err
		}
		accounts[account.ID] = account
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return accounts, nil
}

func insertTransferRow(
	ctx context.Context,
	tx pgx.Tx,
	userID, accountID, targetAccountID string,
	amountMinor int64,
	note *string,
	occurredOn, groupID, operationID string,
) (storedTransaction, error) {
	var stored storedTransaction
	err := scanStoredTransaction(tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, target_account_id, type, amount_minor,
			category, note, occurred_on, spending_type, is_recurring,
			op_group_id, operation_id
		)
		VALUES (
			$1::uuid, $2::uuid, $3::uuid, 'transfer', $4,
			'transfer', $5, $6::date, NULL, false,
			$7::uuid, $8::uuid
		)
		RETURNING `+storedTxColumns+`
	`, userID, accountID, targetAccountID, amountMinor, note, occurredOn, groupID, operationID), &stored)
	if err != nil {
		return storedTransaction{}, err
	}
	return stored, nil
}

func insertCreditPaymentRow(
	ctx context.Context,
	tx pgx.Tx,
	userID, fromAccountID, creditAccountID string,
	amountMinor int64,
	note *string,
	occurredOn, groupID, operationID string,
) (storedTransaction, error) {
	var stored storedTransaction
	err := scanStoredTransaction(tx.QueryRow(ctx, `
		INSERT INTO tx (
			user_id, account_id, target_account_id, type, amount_minor,
			category, note, occurred_on, spending_type, is_recurring,
			op_group_id, operation_id
		)
		VALUES (
			$1::uuid, $2::uuid, $3::uuid, 'credit_payment', $4,
			'credit_card', $5, $6::date, NULL, false,
			$7::uuid, $8::uuid
		)
		RETURNING `+storedTxColumns+`
	`, userID, fromAccountID, creditAccountID, amountMinor, note, occurredOn, groupID, operationID), &stored)
	if err != nil {
		return storedTransaction{}, err
	}
	return stored, nil
}

func updateAccountDelta(ctx context.Context, tx pgx.Tx, userID, accountID string, delta int64) error {
	tag, err := tx.Exec(ctx, `
		UPDATE accounts
		SET balance_minor = balance_minor + $1,
		    revision = revision + 1,
		    updated_at = now()
		WHERE id = $2::uuid AND user_id = $3::uuid
	`, delta, accountID, userID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return ErrAccountNotFound
	}
	return nil
}

func findTransfer(
	ctx context.Context,
	tx pgx.Tx,
	baseOperationID, groupID, outOperationID, inOperationID, fromID, toID string,
) (TransferResult, bool, error) {
	rows, err := tx.Query(ctx, `
		SELECT `+storedTxColumns+`
		FROM tx
		WHERE operation_id IN ($1::uuid, $2::uuid, $3::uuid)
		   OR op_group_id = $4::uuid
	`, baseOperationID, outOperationID, inOperationID, groupID)
	if err != nil {
		return TransferResult{}, false, err
	}
	defer rows.Close()

	transactionsFound := make([]storedTransaction, 0, 2)
	for rows.Next() {
		var stored storedTransaction
		if err := scanStoredTransaction(rows, &stored); err != nil {
			return TransferResult{}, false, err
		}
		transactionsFound = append(transactionsFound, stored)
	}
	if err := rows.Err(); err != nil {
		return TransferResult{}, false, err
	}

	if len(transactionsFound) == 0 {
		return TransferResult{}, false, nil
	}
	if len(transactionsFound) != 2 {
		return TransferResult{}, false, ErrOperationConflict
	}

	var outRow, inRow *storedTransaction
	for i := range transactionsFound {
		stored := &transactionsFound[i]
		if stored.Tx.AccountID == fromID {
			outRow = stored
		}
		if stored.Tx.AccountID == toID {
			inRow = stored
		}
	}
	if outRow == nil || inRow == nil {
		return TransferResult{}, false, ErrOperationConflict
	}
	if outRow.Tx.OperationID != outOperationID || inRow.Tx.OperationID != inOperationID {
		return TransferResult{}, false, ErrOperationConflict
	}
	if outRow.TargetAccountID == nil || *outRow.TargetAccountID != toID {
		return TransferResult{}, false, ErrOperationConflict
	}
	if inRow.TargetAccountID == nil || *inRow.TargetAccountID != fromID {
		return TransferResult{}, false, ErrOperationConflict
	}
	if outRow.Tx.Type != "transfer" || inRow.Tx.Type != "transfer" {
		return TransferResult{}, false, ErrOperationConflict
	}

	return TransferResult{Out: outRow.Tx, In: inRow.Tx}, true, nil
}

func findCreditPayment(
	ctx context.Context,
	tx pgx.Tx,
	baseOperationID, groupID, derivedOperationID, fromID, creditID string,
) (CreditCardRepaymentResult, bool, error) {
	rows, err := tx.Query(ctx, `
		SELECT `+storedTxColumns+`
		FROM tx
		WHERE operation_id IN ($1::uuid, $2::uuid)
		   OR op_group_id = $3::uuid
	`, baseOperationID, derivedOperationID, groupID)
	if err != nil {
		return CreditCardRepaymentResult{}, false, err
	}
	defer rows.Close()

	found := make([]storedTransaction, 0, 1)
	for rows.Next() {
		var stored storedTransaction
		if err := scanStoredTransaction(rows, &stored); err != nil {
			return CreditCardRepaymentResult{}, false, err
		}
		found = append(found, stored)
	}
	if err := rows.Err(); err != nil {
		return CreditCardRepaymentResult{}, false, err
	}

	if len(found) == 0 {
		return CreditCardRepaymentResult{}, false, nil
	}
	if len(found) != 1 {
		return CreditCardRepaymentResult{}, false, ErrOperationConflict
	}

	stored := found[0]
	if stored.Tx.Type != "credit_payment" ||
		stored.Tx.OperationID != derivedOperationID ||
		stored.Tx.AccountID != fromID ||
		stored.TargetAccountID == nil ||
		*stored.TargetAccountID != creditID {
		return CreditCardRepaymentResult{}, false, ErrOperationConflict
	}

	return CreditCardRepaymentResult{Tx: stored.Tx}, true, nil
}

func normalizeUUID(value, field string) (string, error) {
	normalized := strings.ToLower(strings.TrimSpace(value))
	if !isUUID(normalized) {
		return "", fmt.Errorf("%w: %s must be a UUID", ErrValidation, field)
	}
	return normalized, nil
}

func normalizeGroupID(value *string, fallback string) (string, error) {
	if value == nil || strings.TrimSpace(*value) == "" {
		return fallback, nil
	}
	return normalizeUUID(*value, "op_group_id")
}

func normalizeDate(value string) (string, error) {
	parsed, err := time.Parse("2006-01-02", strings.TrimSpace(value))
	if err != nil {
		return "", fmt.Errorf("%w: occurred_on must be YYYY-MM-DD", ErrValidation)
	}
	return parsed.Format("2006-01-02"), nil
}

func normalizeOptionalString(value *string) *string {
	if value == nil {
		return nil
	}
	normalized := strings.TrimSpace(*value)
	if normalized == "" {
		return nil
	}
	return &normalized
}

var uuidNamespace = [16]byte{
	0x6b, 0xa7, 0xb8, 0x10,
	0x9d, 0xad,
	0x11, 0xd1,
	0x80, 0xb4,
	0x00, 0xc0, 0x4f, 0xd4, 0x30, 0xc8,
}

func uuidv5(name string) string {
	hash := sha1.New()
	_, _ = hash.Write(uuidNamespace[:])
	_, _ = hash.Write([]byte(name))
	sum := hash.Sum(nil)

	var bytes [16]byte
	copy(bytes[:], sum[:16])
	bytes[6] = (bytes[6] & 0x0f) | 0x50
	bytes[8] = (bytes[8] & 0x3f) | 0x80
	return formatUUID(bytes)
}

func isUUID(value string) bool {
	if len(value) != 36 {
		return false
	}
	for i := 0; i < len(value); i++ {
		switch i {
		case 8, 13, 18, 23:
			if value[i] != '-' {
				return false
			}
		default:
			char := value[i]
			if !((char >= '0' && char <= '9') ||
				(char >= 'a' && char <= 'f') ||
				(char >= 'A' && char <= 'F')) {
				return false
			}
		}
	}
	return true
}

func formatUUID(bytes [16]byte) string {
	const hex = "0123456789abcdef"
	output := make([]byte, 36)
	index := 0
	for i := 0; i < 16; i++ {
		if i == 4 || i == 6 || i == 8 || i == 10 {
			output[index] = '-'
			index++
		}
		output[index] = hex[bytes[i]>>4]
		output[index+1] = hex[bytes[i]&0x0f]
		index += 2
	}
	return string(output)
}
