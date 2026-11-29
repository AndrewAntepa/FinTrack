-- 0006_debts.up.sql
-- Person-to-person debts and their repayments.

CREATE TABLE debts (
    id                     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                UUID NOT NULL REFERENCES users(id),
    counterparty           TEXT NOT NULL,
    direction              TEXT NOT NULL CHECK (direction IN ('i_owe', 'owed_to_me')),
    original_amount_minor  BIGINT NOT NULL CHECK (original_amount_minor > 0),
    remaining_amount_minor BIGINT NOT NULL CHECK (remaining_amount_minor >= 0),
    description            TEXT NULL,
    due_on                 DATE NULL,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at             TIMESTAMPTZ NULL,
    revision               BIGINT NOT NULL DEFAULT 1
);

CREATE TABLE debt_repayments (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    debt_id      UUID NOT NULL REFERENCES debts(id),
    account_id   UUID NOT NULL REFERENCES accounts(id),
    amount_minor BIGINT NOT NULL CHECK (amount_minor > 0),
    occurred_on  DATE NOT NULL,
    note         TEXT NULL,
    operation_id UUID NOT NULL UNIQUE,
    tx_id        UUID NOT NULL REFERENCES tx(id),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_debts_user_active ON debts (user_id, deleted_at);
CREATE INDEX idx_debts_user_direction ON debts (user_id, direction) WHERE deleted_at IS NULL;
CREATE INDEX idx_debt_repayments_debt ON debt_repayments (debt_id);
