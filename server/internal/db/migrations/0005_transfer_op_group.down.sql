-- 0005_transfer_op_group.down.sql

DROP INDEX IF EXISTS idx_tx_op_group;

CREATE UNIQUE INDEX uq_tx_op_group ON tx (op_group_id) WHERE op_group_id IS NOT NULL;
