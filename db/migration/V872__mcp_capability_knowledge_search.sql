-- Knowledge search capability: retrieval over the knowledge chunks of a project.
--
-- The retrieval implementation lives in the ai-service process (chunk fetching, fusion of the
-- project and global chains, rerank, hit recording), so core forwards it through its own door
-- (GET /internal/knowledge/search). Keeping the door in core preserves the registration
-- invariant: the endpoint catalog reads this process's live request mappings, and a row naming a
-- foreign process would need a second truth source for "does this route exist".
--
-- The door is a lookup, so it rides GET: a POST route would land in the platform write class and
-- demand an idempotency key for a call that changes nothing.
--
-- Replay safety: both inserts skip existing names and keys.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'knowledge.search', 2, 'mcp-capability',
     'Search the knowledge chunks of a project for a query and return the ranked passages with their scores and source documents.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"query":{"type":"string","description":"Search text"},"scene":{"type":"string","description":"Retrieval scene (optional)"},"topK":{"type":"integer","description":"Number of passages to return (optional)"},"taskId":{"type":"integer","description":"Task the search serves (optional)"}},"required":["projectId","query"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/knowledge/search'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('knowledge.search',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'knowledge.search'),
     'mcp.read', 'knowledge', 'none', false, '/knowledge',
     '检索知识库', 'Search the knowledge base', 'active', 2340, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
