-- Registry seed: the capabilities the agent channel serves today.
-- Rows are inserted under the capability key guard so replaying the migration on a
-- database that already carries operator edits changes nothing (same-version replay
-- safety, R94 family). The parameter surface stays code-sourced in the tool catalog
-- until the exposure switch-over batch renders the wire from these rows; until then
-- request_schema carries the declared object root, which is the shape every row must
-- satisfy (the registration DSL refuses a non-object root).
INSERT INTO tp_mcp_capability
    (capability_key, method, path, request_schema, write_flag, scope, rbac_domain,
     confirm_mode, idempotent_required, page_anchor, title_zh, title_en, status, sort_no)
VALUES
    ('create_case', 'POST', '/internal/cases', '{"type":"object"}', true, 'mcp.case', 'cases',
     'none', true, NULL, '新建用例', 'Create case', 'active', 10), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('delete_case', 'POST', '/internal/delete-requests', '{"type":"object"}', true, 'mcp.case', 'cases',
     'confirm', true, NULL, '申请删除用例', 'Request case deletion', 'active', 20), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('tag_case', 'PUT', '/internal/tags/cases/{caseId}/tags', '{"type":"object"}', true, 'mcp.case', 'tags',
     'none', true, NULL, '用例打标签', 'Tag case', 'active', 30), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('get_cases', 'GET', '/internal/cases', '{"type":"object"}', false, 'mcp.read', 'cases',
     'none', false, NULL, '查询用例列表', 'List cases', 'active', 40), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('get_exec_result', 'GET', '/internal/executors/cases/{caseId}/history', '{"type":"object"}', false, 'mcp.read', 'executions',
     'none', false, NULL, '查询执行结果', 'Read execution result', 'active', 50), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('get_script', 'GET', '/internal/scripts/{caseId}', '{"type":"object"}', false, 'mcp.read', 'scripts',
     'none', false, NULL, '查询用例脚本', 'Read case script', 'active', 60), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('list_requirements', 'GET', '/internal/requirements', '{"type":"object"}', false, 'mcp.read', 'requirements',
     'none', false, NULL, '查询需求列表', 'List requirements', 'active', 70), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('list_mock_spaces', 'GET', '/internal/mock/space/list', '{"type":"object"}', false, 'mcp.read', 'mock',
     'none', false, NULL, '查询 Mock 空间', 'List mock spaces', 'active', 80), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('inspect_mock_hits', 'GET', '/internal/mock/hit/list', '{"type":"object"}', false, 'mcp.read', 'mock',
     'none', false, NULL, '查看 Mock 命中', 'Inspect mock hits', 'active', 90), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('create_mock_stub', 'POST', '/internal/mock/stub/create', '{"type":"object"}', true, 'mcp.mock', 'mock',
     'none', true, NULL, '新建 Mock 桩', 'Create mock stub', 'active', 100), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('publish_mock_space', 'POST', '/internal/mock/space/transition', '{"type":"object"}', true, 'mcp.mock', 'mock',
     'confirm', true, NULL, '发布 Mock 空间', 'Publish mock space', 'active', 110), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('doc.upload', 'POST', '/internal/documents', '{"type":"object"}', true, 'mcp.doc', 'documents',
     'none', true, NULL, '上传需求文档', 'Upload requirement document', 'active', 120), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('doc_task.poll', 'GET', '/internal/documents/{id}/extraction', '{"type":"object"}', false, 'mcp.doc', 'documents',
     'none', false, NULL, '查询文档提取进度', 'Poll extraction progress', 'active', 130), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('doc_task.cancel', 'POST', '/internal/documents/{id}/extraction-cancel', '{"type":"object"}', true, 'mcp.doc', 'documents',
     'none', true, NULL, '取消文档提取', 'Cancel extraction task', 'active', 140), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('gen.cases_from_requirement', 'POST', '/internal/ai-batches', '{"type":"object"}', true, 'mcp.gen', 'ai',
     'draft', true, NULL, '需求生成用例', 'Generate cases from requirement', 'active', 150), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('script.writeback', 'POST', '/internal/mcp-confirm/drafts/script-writeback', '{"type":"object"}', true, 'mcp.script', 'scripts',
     'draft', true, NULL, '脚本回写草案', 'Script write-back draft', 'active', 160), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('mcp.review.confirm', 'POST', '/internal/mcp-confirm/confirm', '{"type":"object"}', true, 'mcp.review', 'review',
     'confirm', true, NULL, '会话内确认草案', 'Confirm draft in session', 'active', 170), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('exec.run', 'POST', '/internal/batches', '{"type":"object"}', true, 'mcp.exec', 'executions',
     'confirm', true, NULL, '发起执行批次', 'Start execution batch', 'active', 180), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('exec.status', 'GET', '/internal/batches/{id}', '{"type":"object"}', false, 'mcp.exec', 'executions',
     'none', false, NULL, '查询批次状态', 'Read batch status', 'active', 190), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('exec.cancel', 'POST', '/internal/batches/{id}/cancel', '{"type":"object"}', true, 'mcp.exec', 'executions',
     'none', true, NULL, '取消执行批次', 'Cancel execution batch', 'active', 200), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('report.fetch', 'GET', '/internal/batches/{id}/report', '{"type":"object"}', false, 'mcp.exec', 'executions',
     'none', false, NULL, '获取执行报告', 'Fetch execution report', 'active', 210), -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
    ('tokens.usage', 'GET', '/internal/mcp-tokens/{tokenId}/usage', '{"type":"object"}', false, 'mcp.read', 'tokens',
     'none', false, NULL, '查询令牌用量', 'Read token usage', 'active', 220) -- no-cjk-keep: capability title_zh is user-facing bilingual seed content (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
