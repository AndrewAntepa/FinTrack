-- 0003_accounts.up.sql
-- Accounts and explicit balance adjustments.

CREATE TABLE accounts (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id            UUID NOT NULL REFERENCES users(id),
    name               TEXT NOT NULL,
    type               TEXT NOT NULL CHECK (type IN ('bank', 'card', 'credit_card', 'cash', 'savings', 'other')),
    balance_minor      BIGINT NOT NULL DEFAULT 0,
    credit_limit_minor BIGINT NULL,
    description        TEXT NULL,
    color              TEXT NULL,
    sort_order         INT NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at         TIMESTAMPTZ NULL,
    revision           BIGINT NOT NULL DEFAULT 1
);

CREATE TABLE balance_adjustments (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id   UUID NOT NULL REFERENCES accounts(id),
    operation_id UUID NOT NULL UNIQUE,
    amount_minor BIGINT NOT NULL,
    reason       TEXT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_accounts_user_deleted ON accounts (user_id, deleted_at);
CREATE INDEX idx_accounts_user_sort ON accounts (user_id, sort_order);
CREATE INDEX idx_balance_adjustments_account ON balance_adjustments (account_id);
