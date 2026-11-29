-- 0004_transactions.up.sql
-- Expense/income transactions for step 4a.

CREATE TABLE tx (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                 UUID NOT NULL REFERENCES users(id),
    account_id              UUID NOT NULL REFERENCES accounts(id),
    target_account_id       UUID NULL,
    type                    TEXT NOT NULL CHECK (type IN (
        'expense', 'income', 'transfer', 'credit_payment',
        'balance_adjustment', 'goal_initial', 'goal_deposit',
        'goal_withdraw', 'debt_repayment'
    )),
    amount_minor            BIGINT NOT NULL CHECK (amount_minor > 0),
    category                TEXT NOT NULL,
    note                    TEXT NULL,
    occurred_on             DATE NOT NULL,
    spending_type           TEXT NULL CHECK (
        spending_type IN ('necessary', 'wants', 'impulsive', 'regular')
        OR spending_type IS NULL
    ),
    is_recurring            BOOLEAN NOT NULL DEFAULT false,
    recurring_id            UUID NULL,
    op_group_id             UUID NULL,
    operation_id            UUID NOT NULL UNIQUE,
    reverses_transaction_id UUID NULL REFERENCES tx(id),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at              TIMESTAMPTZ NULL,
    revision                BIGINT NOT NULL DEFAULT 1
);

CREATE INDEX idx_tx_user_occurred ON tx (user_id, occurred_on DESC) WHERE deleted_at IS NULL;
CREATE INDEX idx_tx_account_occurred ON tx (account_id, occurred_on DESC) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX uq_tx_op_group ON tx (op_group_id) WHERE op_group_id IS NOT NULL;
CREATE INDEX idx_tx_reverses ON tx (reverses_transaction_id) WHERE reverses_transaction_id IS NOT NULL;
