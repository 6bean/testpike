-- Migration: user-owned keep-alive verdict rule on the login-state ledger.
-- Which answer of one keep-alive round means "this login is no longer valid" is a
-- per-platform fact (200-with-business-code, wire 401, login redirect, "please sign
-- in" body ...), so it must be configuration, not a branch in code. The column
-- stores the rule document authored on screen; NULL means "use the shipped preset".
-- Document shape and semantics live in KeepAliveVerdictRule (single source).
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

ALTER TABLE tp_login_state
    ADD COLUMN IF NOT EXISTS keepalive_expiry_rule JSONB;

COMMENT ON COLUMN tp_login_state.keepalive_expiry_rule IS
    'Rule document describing which keep-alive answer means the login expired (onMatch expired|alive plus condition rows); NULL keeps the shipped preset';
