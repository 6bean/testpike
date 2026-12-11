-- Document tool family: document read/edit/delete/re-extract and document set management.
--
-- Upload and extraction polling already ship on the seed; this family completes the lifecycle
-- verbs a user can reach on the document page (read one, list, re-extract, delete) and the
-- document set verbs (create, edit, delete, attach, list members), so an agent that starts a
-- document can also finish or clean it up.
--
-- Replay safety: both inserts skip existing names and keys.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'doc.list', 2, 'mcp-capability',
     'List documents of a project with paging, filtered by extraction state or document set.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"doc_set_id":{"type":"integer","description":"Document set id (optional)"},"status":{"type":"string","description":"Extraction state filter (optional)"},"page":{"type":"integer","description":"Page number, default 1"},"size":{"type":"integer","description":"Page size, default 20, max 100"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/documents'), 3, 1, 0),
    (NULL, 'doc.get', 2, 'mcp-capability',
     'Read one document: file name, size, extraction state, page count and its document set.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Document id"},"project_id":{"type":"integer","description":"Project the document belongs to"}},"required":["id","project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/documents/{id}'), 3, 1, 0),
    (NULL, 'doc.reparse', 2, 'mcp-capability',
     'Queue one document for extraction again, discarding the previous parse result; the poll route reports progress.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Document id"},"project_id":{"type":"integer","description":"Project the document belongs to"}},"required":["id","project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/documents/{id}/reparse'), 3, 1, 0),
    (NULL, 'doc.delete', 2, 'mcp-capability',
     'Delete one document together with its chunks and extraction history; requirement points anchored to it keep their text.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Document id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'DELETE', 'url', '/internal/documents/{id}'), 3, 1, 0),
    (NULL, 'doc.chunks', 2, 'mcp-capability',
     'Read the chunk list of one parsed document for citation and review.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Document id"},"page":{"type":"integer","description":"Page number, default 1"},"size":{"type":"integer","description":"Page size, default 20"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/documents/{id}/chunks'), 3, 1, 0),
    (NULL, 'doc_set.list', 2, 'mcp-capability',
     'List document sets of a project with the document count of each set.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"page":{"type":"integer","description":"Page number, default 1"},"size":{"type":"integer","description":"Page size, default 20"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/doc-sets'), 3, 1, 0),
    (NULL, 'doc_set.create', 2, 'mcp-capability',
     'Create one document set that documents can later be attached to.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"name":{"type":"string","description":"Set name"},"description":{"type":"string","description":"Set description (optional)"}},"required":["project_id","name"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/doc-sets'), 3, 1, 0),
    (NULL, 'doc_set.update', 2, 'mcp-capability',
     'Rename or redescription one document set.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Document set id"},"name":{"type":"string","description":"New name (optional)"},"description":{"type":"string","description":"New description (optional)"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'PATCH', 'url', '/internal/doc-sets/{id}'), 3, 1, 0),
    (NULL, 'doc_set.delete', 2, 'mcp-capability',
     'Delete one document set; the documents inside it stay in the project.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Document set id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'DELETE', 'url', '/internal/doc-sets/{id}'), 3, 1, 0),
    (NULL, 'doc_set.attach', 2, 'mcp-capability',
     'Attach a list of documents to one document set.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Document set id"},"document_ids":{"type":"array","items":{"type":"integer"},"description":"Document ids to attach"}},"required":["id","document_ids"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/doc-sets/{id}/assign'), 3, 1, 0),
    (NULL, 'doc_set.members', 2, 'mcp-capability',
     'List the documents currently held by one document set.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Document set id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/doc-sets/{id}/documents'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('doc.list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc.list'),
     'mcp.doc', 'documents', 'none', false, '/documents',
     '文档清单', 'Document list', 'active', 2100, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc.get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc.get'),
     'mcp.doc', 'documents', 'none', false, '/documents',
     '查看文档详情', 'Read a document', 'active', 2110, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc.reparse',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc.reparse'),
     'mcp.doc', 'documents', 'none', true, '/documents',
     '重新提取文档', 'Re-extract a document', 'active', 2120, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc.delete',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc.delete'),
     'mcp.doc', 'documents', 'none', true, '/documents',
     '删除文档', 'Delete a document', 'active', 2130, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc.chunks',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc.chunks'),
     'mcp.doc', 'documents', 'none', false, '/documents',
     '查看文档分段', 'Read document chunks', 'active', 2140, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc_set.list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc_set.list'),
     'mcp.doc', 'documents', 'none', false, '/documents',
     '文档集清单', 'Document set list', 'active', 2150, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc_set.create',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc_set.create'),
     'mcp.doc', 'documents', 'none', true, '/documents',
     '新建文档集', 'Create a document set', 'active', 2160, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc_set.update',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc_set.update'),
     'mcp.doc', 'documents', 'none', true, '/documents',
     '修改文档集', 'Edit a document set', 'active', 2170, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc_set.delete',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc_set.delete'),
     'mcp.doc', 'documents', 'none', true, '/documents',
     '删除文档集', 'Delete a document set', 'active', 2180, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc_set.attach',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc_set.attach'),
     'mcp.doc', 'documents', 'none', true, '/documents',
     '文档集加入文档', 'Attach documents to a set', 'active', 2190, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('doc_set.members',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'doc_set.members'),
     'mcp.doc', 'documents', 'none', false, '/documents',
     '文档集成员清单', 'List documents of a set', 'active', 2200, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
