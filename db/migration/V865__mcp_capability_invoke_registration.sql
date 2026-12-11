-- Register the key-addressed invoke capability.
--
-- The agent channel gets one route for calling any registered capability by its stable key.
-- Registration keeps the single-source shape used by the discovery family: endpoint, request
-- shape and description live on the tool row, grant scope and page anchor live on the capability
-- extension row, and both rows are guarded so replaying this file changes nothing.
--
-- The route ships exposed: the verdict, its execution key and the dispatch face that consumes
-- them land together, so the tool face may advertise it right away. Databases that replayed the
-- earlier revision of this row are repaired by the follow-up exposure migration.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'invoke_capability', 2, 'mcp-capability',
     'Call one registered capability by its key. Read capabilities run through the endpoint door; capabilities that change data answer with the tool name that executes them together with its idempotency and confirmation obligations.',
     '{"type":"object","properties":{"capability_key":{"type":"string","description":"Stable key of the capability to call, as listed by list_capabilities."},"arguments":{"type":"object","description":"Arguments for the addressed capability, shaped by the request schema describe_capability returned."}},"required":["capability_key"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/mcp-capabilities/{capabilityKey}/resolve'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('invoke_capability',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'invoke_capability'),
     'mcp.discover', NULL, 'none', false, '/extensions?tab=mcp',
     '调用能力', 'Invoke a capability', 'active', 1030, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
