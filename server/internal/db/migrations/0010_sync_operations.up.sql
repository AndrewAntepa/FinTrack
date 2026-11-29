-- 0010_sync_operations.up.sql
-- Idempotency log for POST /sync/push.

CREATE TABLE sync_operations (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id        UUID NOT NULL REFERENCES devices(id),
    operation_id     UUID NOT NULL UNIQUE,
    entity           TEXT NOT NULL,
    action           TEXT NOT NULL,
    status           TEXT NOT NULL,
    server_entity_id UUID NULL,
    error_code       TEXT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_sync_operations_device ON sync_operations (device_id, created_at DESC);
