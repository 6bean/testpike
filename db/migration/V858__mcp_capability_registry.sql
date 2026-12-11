-- Capability registry foundation: one row per agent-reachable capability.
-- The registry is the declarative source a later batch renders tool exposure from;
-- rows enter through the registration DSL, which validates them before they land
-- (endpoint exists in the live catalog, request schema has an object root, scope
-- belongs to the token scope domain).
CREATE TABLE IF NOT EXISTS tp_mcp_capability (
    id                  bigserial    PRIMARY KEY,
    capability_key      varchar(64)  NOT NULL UNIQUE,
    method              varchar(8)   NOT NULL,
    path                varchar(256) NOT NULL,
    request_schema      text         NOT NULL,
    write_flag          boolean      NOT NULL DEFAULT false,
    scope               varchar(64)  NOT NULL,
    rbac_domain         varchar(64),
    confirm_mode        varchar(16)  NOT NULL DEFAULT 'none',
    idempotent_required boolean      NOT NULL DEFAULT false,
    page_anchor         varchar(128),
    title_zh            varchar(128) NOT NULL,
    title_en            varchar(128) NOT NULL,
    status              varchar(16)  NOT NULL DEFAULT 'active',
    sort_no             integer      NOT NULL DEFAULT 0,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    updated_at          timestamptz  NOT NULL DEFAULT now()
);

-- Value domains live in the database so a row carrying an unknown method,
-- confirmation mode or lifecycle state cannot land regardless of caller.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_tp_mcp_capability_method') THEN
        ALTER TABLE tp_mcp_capability
            ADD CONSTRAINT ck_tp_mcp_capability_method
            CHECK (method IN ('GET', 'POST', 'PUT', 'PATCH', 'DELETE'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_tp_mcp_capability_confirm_mode') THEN
        ALTER TABLE tp_mcp_capability
            ADD CONSTRAINT ck_tp_mcp_capability_confirm_mode
            CHECK (confirm_mode IN ('none', 'draft', 'confirm'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_tp_mcp_capability_status') THEN
        ALTER TABLE tp_mcp_capability
            ADD CONSTRAINT ck_tp_mcp_capability_status
            CHECK (status IN ('active', 'deprecated', 'draft'));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_tp_mcp_capability_write_idempotent') THEN
        -- A write capability without an idempotency requirement double-executes on
        -- client retry; the registry refuses that shape instead of trusting callers.
        ALTER TABLE tp_mcp_capability
            ADD CONSTRAINT ck_tp_mcp_capability_write_idempotent
            CHECK (NOT write_flag OR idempotent_required);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_tp_mcp_capability_status_sort
    ON tp_mcp_capability (status, sort_no);

COMMENT ON TABLE tp_mcp_capability IS
    'Agent-reachable capabilities with their endpoint binding, permission scope and confirmation mode';
COMMENT ON COLUMN tp_mcp_capability.request_schema IS
    'JSON Schema document describing the capability input; root must be an object';
