-- 0001_init.up.sql
-- Infrastructure only. No domain tables in step 1.

CREATE TABLE IF NOT EXISTS app_meta (
    id         BIGSERIAL PRIMARY KEY,
    key        TEXT NOT NULL UNIQUE,
    value      TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO app_meta (key, value)
VALUES ('schema_epoch', '1')
ON CONFLICT (key) DO NOTHING;
