-- Knowledge tool family: reading of knowledge documents and their contributed passages.
--
-- Every route here is read-only, so the family asks for the read scope: an agent may search and
-- cite knowledge without gaining any write surface. Knowledge documents enter the base through
-- the document and sync paths that already ship; this family only exposes lookup.
--
-- Replay safety: both inserts skip existing names and keys.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'knowledge.list_docs', 2, 'mcp-capability',
     'List knowledge documents of a project with paging, filtered by source type or ingestion state.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"source_type":{"type":"string","description":"Source type filter (optional)"},"status":{"type":"string","description":"Ingestion state filter (optional)"},"page":{"type":"integer","description":"Page number, default 1"},"size":{"type":"integer","description":"Page size, default 20"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/knowledge/docs'), 3, 1, 0),
    (NULL, 'knowledge.get_doc', 2, 'mcp-capability',
     'Read one knowledge document: title, source, ingestion state and chunk count.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Knowledge document id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/knowledge/docs/{id}'), 3, 1, 0),
    (NULL, 'knowledge.doc_hits', 2, 'mcp-capability',
     'List the passages a knowledge document contributed, for citation and coverage review.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Knowledge document id"},"page":{"type":"integer","description":"Page number, default 1"},"size":{"type":"integer","description":"Page size, default 20"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/knowledge/docs/{id}/hits'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('knowledge.list_docs',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'knowledge.list_docs'),
     'mcp.read', 'knowledge', 'none', false, '/knowledge',
     '知识文档清单', 'Knowledge document list', 'active', 2310, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('knowledge.get_doc',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'knowledge.get_doc'),
     'mcp.read', 'knowledge', 'none', false, '/knowledge',
     '查看知识文档', 'Read a knowledge document', 'active', 2320, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('knowledge.doc_hits',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'knowledge.doc_hits'),
     'mcp.read', 'knowledge', 'none', false, '/knowledge',
     '知识文档分段', 'Knowledge document passages', 'active', 2330, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
