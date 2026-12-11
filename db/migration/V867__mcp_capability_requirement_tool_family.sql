-- Requirement tool family: read, create, edit, delete and re-link requirement points.
--
-- The registry owns scope, confirmation obligations and the page anchor; endpoint, request
-- shape and write class live on the tool row (single-source shape from the capability
-- foundation). Writes that change requirement points ask for the requirement scope; the two
-- routes that only move the case <-> requirement link ask for the case scope, because the
-- object they mutate is the case's attachment.
--
-- Replay safety: tool inserts skip names that already exist, capability rows skip keys that
-- already exist.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'requirement.get', 2, 'mcp-capability',
     'Read one requirement point: title, body, anchor to the source document and the cases linked to it.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Requirement point id"},"project_id":{"type":"integer","description":"Project the point belongs to"}},"required":["id","project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/requirements/{id}'), 3, 1, 0),
    (NULL, 'requirement.create', 2, 'mcp-capability',
     'Create one requirement point under a project, optionally anchored to a source document.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"title":{"type":"string","description":"Point title"},"body":{"type":"string","description":"Point body"},"document_id":{"type":"integer","description":"Source document id (optional)"}},"required":["project_id","title","body"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/requirements'), 3, 1, 0),
    (NULL, 'requirement.update', 2, 'mcp-capability',
     'Edit the title or body of one requirement point; a new version row is written so the previous text stays readable.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Requirement point id"},"title":{"type":"string","description":"New title"},"body":{"type":"string","description":"New body"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'PUT', 'url', '/internal/requirements/{id}'), 3, 1, 0),
    (NULL, 'requirement.delete', 2, 'mcp-capability',
     'Delete one requirement point together with its version history.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Requirement point id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'DELETE', 'url', '/internal/requirements/{id}'), 3, 1, 0),
    (NULL, 'requirement.batch_delete', 2, 'mcp-capability',
     'Delete several requirement points in one call and report which ids were removed.',
     '{"type":"object","properties":{"ids":{"type":"array","items":{"type":"integer"},"description":"Requirement point ids"}},"required":["ids"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/requirements/batch-delete'), 3, 1, 0),
    (NULL, 'requirement.link_cases', 2, 'mcp-capability',
     'Attach a list of existing cases to one requirement point.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Requirement point id"},"case_ids":{"type":"array","items":{"type":"integer"},"description":"Case ids to attach"}},"required":["id","case_ids"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/requirements/{id}/cases'), 3, 1, 0),
    (NULL, 'requirement.unlink_case', 2, 'mcp-capability',
     'Detach one case from one requirement point; the case itself is untouched.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Requirement point id"},"case_id":{"type":"integer","description":"Case id to detach"}},"required":["id","case_id"]}'::jsonb,
     1, jsonb_build_object('method', 'DELETE', 'url', '/internal/requirements/{id}/cases/{caseId}'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('requirement.get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'requirement.get'),
     'mcp.read', 'requirements', 'none', false, '/requirements',
     '查看需求点', 'Read a requirement point', 'active', 2000, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('requirement.create',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'requirement.create'),
     'mcp.requirement', 'requirements', 'none', true, '/requirements',
     '新建需求点', 'Create a requirement point', 'active', 2010, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('requirement.update',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'requirement.update'),
     'mcp.requirement', 'requirements', 'none', true, '/requirements',
     '修改需求点', 'Edit a requirement point', 'active', 2020, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('requirement.delete',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'requirement.delete'),
     'mcp.requirement', 'requirements', 'none', true, '/requirements',
     '删除需求点', 'Delete a requirement point', 'active', 2030, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('requirement.batch_delete',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'requirement.batch_delete'),
     'mcp.requirement', 'requirements', 'none', true, '/requirements',
     '批量删除需求点', 'Delete requirement points in bulk', 'active', 2040, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('requirement.link_cases',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'requirement.link_cases'),
     'mcp.case', 'requirements', 'none', true, '/requirements',
     '需求点关联用例', 'Attach cases to a requirement point', 'active', 2050, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('requirement.unlink_case',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'requirement.unlink_case'),
     'mcp.case', 'requirements', 'none', true, '/requirements',
     '需求点解除用例', 'Detach a case from a requirement point', 'active', 2060, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
