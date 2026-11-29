-- 0008_reference_entities.up.sql
-- Reference entities: budgets, recurring templates, favorite templates,
-- and user classification rules. No balance side effects.

CREATE TABLE budgets (
    id                        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                   UUID NOT NULL REFERENCES users(id),
    category                  TEXT NOT NULL,
    limit_minor               BIGINT NOT NULL CHECK (limit_minor > 0),
    account_id                UUID NULL REFERENCES accounts(id),
    is_active                 BOOLEAN NOT NULL DEFAULT true,
    warning_threshold_percent INT NOT NULL DEFAULT 80 CHECK (warning_threshold_percent BETWEEN 1 AND 100),
    created_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at                TIMESTAMPTZ NULL,
    revision                  BIGINT NOT NULL DEFAULT 1
);

CREATE TABLE recurring_tx (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID NOT NULL REFERENCES users(id),
    type           TEXT NOT NULL CHECK (type IN ('expense', 'income')),
    amount_minor   BIGINT NOT NULL CHECK (amount_minor > 0),
    category       TEXT NOT NULL,
    account_id     UUID NOT NULL REFERENCES accounts(id),
    frequency      TEXT NOT NULL CHECK (frequency IN ('daily', 'weekly', 'monthly', 'yearly')),
    start_on       DATE NOT NULL,
    end_on         DATE NULL,
    next_run_on    DATE NOT NULL,
    last_run_on    DATE NULL,
    is_active      BOOLEAN NOT NULL DEFAULT true,
    note           TEXT NULL,
    spending_type  TEXT NULL CHECK (spending_type IN ('necessary', 'wants', 'impulsive', 'regular') OR spending_type IS NULL),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ NULL,
    revision       BIGINT NOT NULL DEFAULT 1
);

CREATE TABLE favorite_tx (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID NOT NULL REFERENCES users(id),
    name           TEXT NOT NULL,
    type           TEXT NOT NULL CHECK (type IN ('expense', 'income')),
    amount_minor   BIGINT NOT NULL CHECK (amount_minor > 0),
    category       TEXT NOT NULL,
    account_id     UUID NOT NULL REFERENCES accounts(id),
    note           TEXT NULL,
    spending_type  TEXT NULL CHECK (spending_type IN ('necessary', 'wants', 'impulsive', 'regular') OR spending_type IS NULL),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ NULL,
    revision       BIGINT NOT NULL DEFAULT 1
);

CREATE TABLE user_classification_rules (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID NOT NULL REFERENCES users(id),
    pattern        TEXT NOT NULL,
    category       TEXT NOT NULL,
    spending_type  TEXT NOT NULL CHECK (spending_type IN ('necessary', 'wants', 'impulsive', 'regular')),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at     TIMESTAMPTZ NULL,
    revision       BIGINT NOT NULL DEFAULT 1
);

CREATE INDEX idx_budgets_user_active ON budgets (user_id, deleted_at);
CREATE INDEX idx_recurring_tx_user_active ON recurring_tx (user_id, deleted_at);
CREATE INDEX idx_recurring_tx_next_run ON recurring_tx (next_run_on) WHERE is_active AND deleted_at IS NULL;
CREATE INDEX idx_favorite_tx_user_active ON favorite_tx (user_id, deleted_at);
CREATE UNIQUE INDEX uq_favorite_tx_user_name ON favorite_tx (user_id, name) WHERE deleted_at IS NULL;
CREATE INDEX idx_classification_rules_user ON user_classification_rules (user_id, deleted_at);
