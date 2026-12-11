-- The capability registry becomes a one-to-one extension of the tool registry.
--
-- Before this migration the registry re-declared nothing but still owned the
-- endpoint, the request schema and the write flag: a second copy of facts that
-- already live on tp_tool, so a route change had to be applied twice or the two
-- faces drifted apart. The registry keeps only what a tool row cannot express
-- (grant scope, confirmation mode, page anchor, exposure state) and joins the
-- tool row by tool_id; endpoint fields derive from tp_tool.exec_spec and
-- tp_tool.input_schema from here on.
--
-- Existing capability rows migrate into the tool registry first so the join has a
-- target. Replaying this file is safe: the tool insert is guarded by name, the
-- binding only touches rows not yet bound, and the constraint/index blocks check
-- for their own presence.

-- 1) Own the extension columns.
ALTER TABLE tp_mcp_capability
    ADD COLUMN IF NOT EXISTS tool_id bigint;

ALTER TABLE tp_mcp_capability
    ADD COLUMN IF NOT EXISTS expose_status varchar(16) NOT NULL DEFAULT 'exposed';

-- 2) Migrate every registered capability into the tool registry as a system-level
--    published HTTP tool; the endpoint comes from the capability row it replaces.
INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
SELECT NULL,
       c.capability_key,
       2,
       'mcp-capability',
       c.title_zh,
       c.request_schema::jsonb,
       1,
       jsonb_build_object('method', c.method, 'url', c.path),
       3,
       1,
       0
FROM tp_mcp_capability c
WHERE NOT EXISTS (
    SELECT 1 FROM tp_tool t
    WHERE t.project_id IS NULL AND t.name = c.capability_key);

-- 3) Bind each capability row to its tool row.
UPDATE tp_mcp_capability c
SET tool_id = t.id
FROM tp_tool t
WHERE c.tool_id IS NULL
  AND t.project_id IS NULL
  AND t.name = c.capability_key;

-- 4) Enforce the join: a capability without a tool row has no endpoint to serve.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM tp_mcp_capability WHERE tool_id IS NULL) THEN
        ALTER TABLE tp_mcp_capability ALTER COLUMN tool_id SET NOT NULL;
    ELSE
        RAISE EXCEPTION 'capability rows without a tool binding must be reconciled before the join can be enforced';
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_tp_mcp_capability_tool') THEN
        ALTER TABLE tp_mcp_capability
            ADD CONSTRAINT fk_tp_mcp_capability_tool
            FOREIGN KEY (tool_id) REFERENCES tp_tool(id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_tp_mcp_capability_expose_status') THEN
        ALTER TABLE tp_mcp_capability
            ADD CONSTRAINT ck_tp_mcp_capability_expose_status
            CHECK (expose_status IN ('exposed', 'hidden'));
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_tp_mcp_capability_tool
    ON tp_mcp_capability (tool_id);

COMMENT ON COLUMN tp_mcp_capability.tool_id IS
    'Tool row this capability extends; endpoint, request schema and write flag derive from it';
COMMENT ON COLUMN tp_mcp_capability.expose_status IS
    'Whether the capability is rendered on the agent tool face (exposed) or held back (hidden)';
