-- 0002_auth.down.sql
-- Drop authentication tables in reverse dependency order.

DROP TABLE IF EXISTS audit_log;
DROP TABLE IF EXISTS pairing_codes;
DROP TABLE IF EXISTS devices;
DROP TABLE IF EXISTS users;
