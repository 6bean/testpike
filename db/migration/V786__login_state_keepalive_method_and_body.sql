-- Migration: keep-alive request method and body template on the login-state ledger.
-- Until now a keep-alive round could only replay a bare GET, so a session that is
-- refreshed by posting a payload (refresh endpoint, form login) could not be kept
-- alive at all. This adds the two data fields the send path needs:
--   * keepalive_method is the HTTP verb of one keep-alive round (GET / POST / PUT).
--     The accepted verb family stays owned by the "test now" door's single
--     whitelist, so no CHECK constraint mirrors that list here - a second copy
--     would drift the moment a verb is added.
--   * keepalive_body_template is the request body template sent with non-GET
--     rounds; the {{CRED:<key>}} placeholder is filled from the vault at send
--     time, so only the template is ever stored.
-- Existing rows keep the historical behaviour with zero drift: the default verb
-- is GET and the body template is empty, which is byte-identical to the bare GET
-- every enrolled row sends today.
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

ALTER TABLE tp_login_state
    ADD COLUMN IF NOT EXISTS keepalive_method VARCHAR(8) NOT NULL DEFAULT 'GET';

ALTER TABLE tp_login_state
    ADD COLUMN IF NOT EXISTS keepalive_body_template TEXT;

COMMENT ON COLUMN tp_login_state.keepalive_method IS
    'HTTP verb of one keep-alive round (GET/POST/PUT); GET is the shipped default so rows enrolled before this column keep their exact behaviour';

COMMENT ON COLUMN tp_login_state.keepalive_body_template IS
    'Request body template sent with non-GET rounds; the {{CRED:<key>}} placeholder is filled from the vault at send time and only the template is stored; empty for GET';
