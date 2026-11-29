-- 0007_goals.up.sql
-- Savings goals.

CREATE TABLE goals (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id              UUID NOT NULL REFERENCES users(id),
    name                 TEXT NOT NULL,
    target_amount_minor  BIGINT NOT NULL CHECK (target_amount_minor > 0),
    saved_amount_minor   BIGINT NOT NULL DEFAULT 0 CHECK (saved_amount_minor >= 0),
    target_on            DATE NULL,
    description          TEXT NULL,
    icon                 TEXT NULL,
    priority             TEXT NOT NULL DEFAULT 'medium' CHECK (priority IN ('low', 'medium', 'high')),
    status               TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'completed')),
    include_in_total     BOOLEAN NOT NULL DEFAULT true,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at           TIMESTAMPTZ NULL,
    revision             BIGINT NOT NULL DEFAULT 1
);

CREATE INDEX idx_goals_user_active ON goals (user_id, deleted_at);
CREATE INDEX idx_goals_user_status ON goals (user_id, status) WHERE deleted_at IS NULL;
