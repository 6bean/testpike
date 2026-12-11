-- Register the discovery door as capabilities themselves.
--
-- The agent channel learns what it may address by calling three routes; a route
-- nobody registered would show up in the census as an executable capability with
-- no entry. Registration lives in the tool registry (endpoint, request shape,
-- write class) plus the capability extension row (grant scope, page anchor,
-- exposure state), which is the one place a capability is declared.
--
-- Replay safety: both inserts skip keys that already exist, so re-running the file
-- on a database that carries operator edits changes nothing.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'list_capabilities', 2, 'mcp-capability',
     'List the capabilities this token may address, one page at a time.',
     '{"type":"object","properties":{"domain":{"type":"string"},"keyword":{"type":"string"},"page":{"type":"integer"},"pageSize":{"type":"integer"},"scope":{"type":"array","items":{"type":"string"}}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/mcp-capabilities'), 3, 1, 0),
    (NULL, 'search_capabilities', 2, 'mcp-capability',
     'Find capabilities whose key, titles or path match a keyword.',
     '{"type":"object","properties":{"keyword":{"type":"string"},"scope":{"type":"array","items":{"type":"string"}}},"required":["keyword"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/mcp-capabilities/search'), 3, 1, 0),
    (NULL, 'describe_capability', 2, 'mcp-capability',
     'Describe one capability: request shape, write class, scope and page anchor.',
     '{"type":"object","properties":{"capabilityKey":{"type":"string"},"scope":{"type":"array","items":{"type":"string"}}},"required":["capabilityKey"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/mcp-capabilities/{capabilityKey}'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('list_capabilities',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'list_capabilities'),
     'mcp.discover', NULL, 'none', false, '/extensions?tab=mcp',
     '能力清单', 'Capability list', 'active', 1000, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('search_capabilities',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'search_capabilities'),
     'mcp.discover', NULL, 'none', false, '/extensions?tab=mcp',
     '搜索能力', 'Search capabilities', 'active', 1010, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('describe_capability',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'describe_capability'),
     'mcp.discover', NULL, 'none', false, '/extensions?tab=mcp',
     '查看能力详情', 'Describe a capability', 'active', 1020, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
