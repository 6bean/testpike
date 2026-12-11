-- Case asset tool family: edit, batch edit, review verdicts, recycle-bin restore, comments,
-- favorites, the tag set and the defect linkage around existing cases.
--
-- The registry owns scope, confirmation obligations and the page anchor; endpoint, request
-- shape and write class live on the tool row (single-source shape from the capability
-- foundation). Read rows ride mcp.read; case-content writes ride mcp.case; the two review
-- verdict routes ride mcp.review because the object they mutate is the review state, not the
-- case body. Comment and favorite doors take a userId parameter that the identity anchor
-- restamps to the calling operator, so the schema never asks the agent to name a user.
--
-- Existing coverage (get_cases, create_case, delete_case, tag_case) is not re-declared here.
-- The four names the dialog-side tool seed initializers own as FC routing contracts
-- (case.create/case.update/case.review plus the tag write pair) are deliberately NOT reused:
-- a capability row bound to a chat-shaped tool row (absolute url, empty method) would expose
-- the agent face with a door the invoker cannot route. These rows carry distinct names.
--
-- Replay safety: tool inserts skip names that already exist, capability rows skip keys that
-- already exist.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'case.get', 2, 'mcp-capability',
     'Read one test case with its steps, review state and version number (the version is needed to update or restore it).',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Case id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/cases/{id}'), 3, 1, 0),
    (NULL, 'case.edit', 2, 'mcp-capability',
     'Edit the fields of one test case through optimistic locking; a stale version is refused with a conflict.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Case id"},"input":{"type":"object","description":"Fields to change (title, precondition, expectedResult and similar editable fields)"},"version":{"type":"integer","description":"Version read from case.get"}},"required":["id","input","version"]}'::jsonb,
     1, jsonb_build_object('method', 'PUT', 'url', '/internal/cases/{id}'), 3, 1, 0),
    (NULL, 'case.batch_edit', 2, 'mcp-capability',
     'Change stage, priority or tags of several cases in one call; each item is validated and the result reports succeeded and failed ids.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"case_ids":{"type":"array","items":{"type":"integer"},"description":"Case ids to edit"},"stage":{"type":"integer","description":"New stage (optional)"},"priority":{"type":"integer","description":"New priority (optional)"},"tag_ids":{"type":"array","items":{"type":"integer"},"description":"Replacement tag set (optional)"}},"required":["project_id","case_ids"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/cases/batch-edit'), 3, 1, 0),
    (NULL, 'case.review_submit', 2, 'mcp-capability',
     'Record a review verdict (approve, reject or request changes) for one test case with an optional remark.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Case id"},"action":{"type":"string","description":"Verdict action"},"remark":{"type":"string","description":"Reviewer remark (optional)"},"version":{"type":"integer","description":"Version read from case.get"}},"required":["id","action","version"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/cases/{id}/review'), 3, 1, 0),
    (NULL, 'case.batch_review', 2, 'mcp-capability',
     'Apply one review verdict to a batch of cases and report which items passed and which were refused.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"action":{"type":"string","description":"Verdict action"},"remark":{"type":"string","description":"Reviewer remark (optional)"},"case_ids":{"type":"array","items":{"type":"integer"},"description":"Case ids to review"}},"required":["project_id","action"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/cases/batch-review'), 3, 1, 0),
    (NULL, 'case.restore', 2, 'mcp-capability',
     'Restore one soft-deleted case from the recycle bin back to the active list.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Case id"},"version":{"type":"integer","description":"Version read from the recycle-bin entry"}},"required":["id","version"]}'::jsonb,
     1, jsonb_build_object('method', 'PUT', 'url', '/internal/cases/{id}/restore'), 3, 1, 0),
    (NULL, 'case.recycle_list', 2, 'mcp-capability',
     'List the soft-deleted cases of a project with pagination and an optional keyword filter.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"keyword":{"type":"string","description":"Title filter (optional)"},"page":{"type":"integer","description":"Page number (optional)"},"size":{"type":"integer","description":"Page size (optional)"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/cases/recycle-bin'), 3, 1, 0),
    (NULL, 'case.comment_list', 2, 'mcp-capability',
     'Read the comment thread of one host object (a case, a requirement or a document).',
     '{"type":"object","properties":{"host_type":{"type":"string","description":"Host type"},"host_id":{"type":"integer","description":"Host id"}},"required":["host_type","host_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/comments'), 3, 1, 0),
    (NULL, 'case.comment_add', 2, 'mcp-capability',
     'Post a comment on one host object; the author is the calling operator, mentions are ids inside the body.',
     '{"type":"object","properties":{"host_type":{"type":"string","description":"Host type"},"host_id":{"type":"integer","description":"Host id"},"content":{"type":"string","description":"Comment text"}},"required":["host_type","host_id","content"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/comments'), 3, 1, 0),
    (NULL, 'case.favorite_add', 2, 'mcp-capability',
     'Pin one entity (a case or another favoritable object) to the calling operator favorites.',
     '{"type":"object","properties":{"entity_type":{"type":"string","description":"Entity type"},"entity_id":{"type":"integer","description":"Entity id"}},"required":["entity_type","entity_id"]}'::jsonb,
     1, jsonb_build_object('method', 'PUT', 'url', '/internal/favorites/{entityType}/{entityId}'), 3, 1, 0),
    (NULL, 'case.favorite_remove', 2, 'mcp-capability',
     'Remove one entity from the calling operator favorites.',
     '{"type":"object","properties":{"entity_type":{"type":"string","description":"Entity type"},"entity_id":{"type":"integer","description":"Entity id"}},"required":["entity_type","entity_id"]}'::jsonb,
     1, jsonb_build_object('method', 'DELETE', 'url', '/internal/favorites/{entityType}/{entityId}'), 3, 1, 0),
    (NULL, 'tag.list', 2, 'mcp-capability',
     'List the tag set of a project with its usage statistics.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/tags'), 3, 1, 0),
    (NULL, 'tag.add', 2, 'mcp-capability',
     'Create one tag inside a project tag set.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"name":{"type":"string","description":"Tag name"},"type":{"type":"integer","description":"Tag type (optional)"}},"required":["project_id","name"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/tags'), 3, 1, 0),
    (NULL, 'tag.consolidate', 2, 'mcp-capability',
     'Merge one tag into another so every case attachment moves to the surviving tag.',
     '{"type":"object","properties":{"from_tag_id":{"type":"integer","description":"Tag that disappears"},"to_tag_id":{"type":"integer","description":"Tag that survives"}},"required":["from_tag_id","to_tag_id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/tags/merge'), 3, 1, 0),
    (NULL, 'defect.link', 2, 'mcp-capability',
     'Attach one defect record (an external key or a library defect) to a failed case.',
     '{"type":"object","properties":{"case_id":{"type":"integer","description":"Case id"},"defect_key":{"type":"string","description":"Defect identifier"},"defect_status":{"type":"string","description":"Defect status (optional)"}},"required":["case_id","defect_key"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/defects'), 3, 1, 0),
    (NULL, 'defect.list_by_case', 2, 'mcp-capability',
     'List the defect records linked to one case.',
     '{"type":"object","properties":{"case_id":{"type":"integer","description":"Case id"}},"required":["case_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/defects'), 3, 1, 0),
    (NULL, 'defect.update_status', 2, 'mcp-capability',
     'Move one linked defect to a new status through optimistic locking.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Defect record id"},"defect_status":{"type":"string","description":"New defect status"},"version":{"type":"integer","description":"Version read from the defect row"}},"required":["id","defect_status","version"]}'::jsonb,
     1, jsonb_build_object('method', 'PUT', 'url', '/internal/defects/{id}/status'), 3, 1, 0),
    (NULL, 'defect_library.list', 2, 'mcp-capability',
     'List the defect library of a project with filters for status, severity, keyword and case.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"status":{"type":"integer","description":"Status filter (optional)"},"severity":{"type":"integer","description":"Severity filter (optional)"},"case_id":{"type":"integer","description":"Filter defects linked to one case (optional)"},"keyword":{"type":"string","description":"Title filter (optional)"},"page":{"type":"integer","description":"Page number (optional)"},"size":{"type":"integer","description":"Page size (optional)"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/defect-library'), 3, 1, 0),
    (NULL, 'defect_library.create', 2, 'mcp-capability',
     'Register one defect in the project defect library, optionally linked to the failing case.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"title":{"type":"string","description":"Defect title"},"description":{"type":"string","description":"Defect description (optional)"},"case_id":{"type":"integer","description":"Case that surfaced the defect (optional)"}},"required":["project_id","title"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/defect-library'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('case.get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.get'),
     'mcp.read', 'cases', 'none', false, '/cases',
     '查看用例详情', 'Read a test case', 'active', 2400, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.edit',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.edit'),
     'mcp.case', 'cases', 'none', true, '/cases',
     '编辑用例', 'Edit a test case', 'active', 2410, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.batch_edit',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.batch_edit'),
     'mcp.case', 'cases', 'none', true, '/cases',
     '批量编辑用例', 'Batch-edit test cases', 'active', 2420, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.review_submit',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.review_submit'),
     'mcp.review', 'cases', 'none', true, '/review',
     '评审用例', 'Review a test case', 'active', 2430, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.batch_review',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.batch_review'),
     'mcp.review', 'cases', 'none', true, '/review',
     '批量改审用例', 'Batch-review test cases', 'active', 2440, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.restore',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.restore'),
     'mcp.case', 'cases', 'none', true, '/cases',
     '回收站恢复用例', 'Restore a case from the recycle bin', 'active', 2450, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.recycle_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.recycle_list'),
     'mcp.read', 'cases', 'none', false, '/cases',
     '查看回收站', 'List recycled cases', 'active', 2460, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.comment_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.comment_list'),
     'mcp.read', 'comments', 'none', false, '/cases',
     '查看评论', 'Read the comments of an object', 'active', 2470, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.comment_add',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.comment_add'),
     'mcp.case', 'comments', 'none', true, '/cases',
     '发表评论', 'Post a comment', 'active', 2480, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.favorite_add',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.favorite_add'),
     'mcp.case', 'favorites', 'none', true, '/cases',
     '收藏对象', 'Pin an entity to favorites', 'active', 2490, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('case.favorite_remove',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'case.favorite_remove'),
     'mcp.case', 'favorites', 'none', true, '/cases',
     '取消收藏', 'Remove an entity from favorites', 'active', 2500, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('tag.list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'tag.list'),
     'mcp.read', 'tags', 'none', false, '/tags',
     '查看标签集', 'List the tag set', 'active', 2510, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('tag.add',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'tag.add'),
     'mcp.case', 'tags', 'none', true, '/tags',
     '新建标签', 'Create a tag', 'active', 2520, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('tag.consolidate',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'tag.consolidate'),
     'mcp.case', 'tags', 'none', true, '/tags',
     '合并标签', 'Merge two tags', 'active', 2530, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('defect.link',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'defect.link'),
     'mcp.case', 'defects', 'none', true, '/cases',
     '关联缺陷到用例', 'Link a defect to a case', 'active', 2540, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('defect.list_by_case',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'defect.list_by_case'),
     'mcp.read', 'defects', 'none', false, '/cases',
     '查看用例缺陷', 'List defects of a case', 'active', 2550, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('defect.update_status',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'defect.update_status'),
     'mcp.case', 'defects', 'none', true, '/cases',
     '更新缺陷状态', 'Update a defect status', 'active', 2560, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('defect_library.list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'defect_library.list'),
     'mcp.read', 'defects', 'none', false, '/defects',
     '查看缺陷库', 'List the defect library', 'active', 2570, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('defect_library.create',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'defect_library.create'),
     'mcp.case', 'defects', 'none', true, '/defects',
     '登记缺陷库条目', 'Register a defect in the library', 'active', 2580, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
