-- 0009_sync_state.up.sql
-- Per-device pull cursor. Push/outbox is intentionally out of scope.

CREATE TABLE device_sync_state (
    device_id            UUID PRIMARY KEY REFERENCES devices(id),
    last_pulled_at       TIMESTAMPTZ NOT NULL DEFAULT '1970-01-01',
    last_pulled_id       UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    full_resync_required BOOLEAN NOT NULL DEFAULT false,
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);
