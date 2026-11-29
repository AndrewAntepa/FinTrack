-- 0005_transfer_op_group.up.sql
-- Composite operations (transfers) require multiple tx rows per op_group_id.
-- Replace the unique index from 0004 with a non-unique lookup index.

DROP INDEX IF EXISTS uq_tx_op_group;

CREATE INDEX idx_tx_op_group ON tx (op_group_id) WHERE op_group_id IS NOT NULL;
