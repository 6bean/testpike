-- Register the eleven internal endpoints the MCP capability face, the token
-- management face and the knowledge search door put on the catalog, and re-pin
-- the execution/report door flips by endpoint key instead of by row id.
--
-- Why a second pass: the earlier flips pinned their rows by numeric id, but an
-- id is a projection of one database's replay order, not an identity. On a
-- fresh schema-init replay the ids designate other endpoints, so those updates
-- silently no-opped and the catalog rows stayed closed while the tests (also
-- id-pinned) kept passing on the developer database. A governance row is
-- identified by its endpoint key; stating the flips that way makes first
-- install and every upgrade converge to the same posture.
--
-- Verdicts follow the registration policy: an anchored read the door already
-- serves opens; credentials and write landings stay closed with a reader-facing
-- reason. Every statement is idempotent (ON CONFLICT DO NOTHING / guarded
-- updates), so re-running this file is a no-op.

INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/api-tokens/{id}', 0, 0, NULL, '该接口涉及凭证或密钥材料，不开放到对话，请在对应管理页面操作'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('GET /internal/knowledge/search', 1, 1, '按项目范围查询知识库数据（项目由会话自动带入，无需手填）', NULL), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('GET /internal/mcp-capabilities', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('GET /internal/mcp-capabilities/search', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('GET /internal/mcp-capabilities/{capabilityKey}', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('GET /internal/mcp-capabilities/{capabilityKey}/resolve', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('GET /internal/mcp-tools/definitions', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('POST /internal/api-tokens/{id}/rotate', 0, 0, NULL, '机器令牌属于凭证，不开放到对话；请在令牌管理页面操作'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('POST /internal/mcp-capabilities/{capabilityKey}/invoke', 0, 0, NULL, '变更类操作暂未开放到对话，请在对应功能页面执行'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('POST /internal/mcp-confirm/drafts/tool-write', 0, 0, NULL, '变更类操作暂未开放到对话，请在对应功能页面执行'), -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
    ('PUT /internal/api-tokens/{id}', 0, 0, NULL, '机器令牌属于凭证，不开放到对话；请在令牌管理页面操作') -- no-cjk-keep: business seed data (governance reader-facing reason, zh-first)
ON CONFLICT (endpoint_key) DO NOTHING;

-- Batch verdict and process-run reads: the same row-anchor shape the batch
-- detail rows already ship (membership through the shared row lookup).
UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       row_owner_entity = 'batch',
       row_owner_id_param = 'id',
       exclude_reason = NULL,
       updated_at = now()
 WHERE endpoint_key IN ('GET /internal/batches/{id}/verdict',
                        'GET /internal/batches/{id}/process-runs')
   AND (reachable = 0 OR scope_verified = 0);

-- Report-center detail: report row anchor through the report row bridge.
UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       row_owner_entity = 'report',
       row_owner_id_param = 'id',
       exclude_reason = NULL,
       updated_at = now()
 WHERE endpoint_key = 'GET /internal/report-center/{id}'
   AND (reachable = 0 OR scope_verified = 0);

-- Report-center list and program overview: aligned inside core (scope door and
-- service-side visible-project filter), so the catalog row carries no anchor.
UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       exclude_reason = NULL,
       updated_at = now()
 WHERE endpoint_key IN ('GET /internal/report-center',
                        'GET /internal/report-center/program-overview')
   AND (reachable = 0 OR scope_verified = 0);

-- Merge the two faces of the built-in requirement tools into one contract.
--
-- One row serves two clients: the dialog needs x-write plus the draftObjectType
-- anchor (a token-less call becomes a confirmable card, never a write), and the
-- MCP tool face needs the endpoint's real parameters. A capability-family
-- migration seeded both names first with the endpoint shape only, so a fresh
-- install carried neither anchor and the built-in seeder's name guard skipped
-- the pair — the dialog's requirement draft simply did not exist there while the
-- developer database was fine.
--
-- Reported decision: keep ONE row per tool, union of the parameters, the
-- minimal required set (title to create; the version anchors to update), and
-- both anchors plus x-write. Guarded on the anchor being absent, so a converged
-- database (including rows an operator edited through the tools page) is
-- untouched and a replay writes zero rows.
UPDATE tp_tool
   SET exec_spec = exec_spec || jsonb_build_object('intent', name,
                                                   'draftObjectType', 'REQUIREMENT_WRITE'),
       input_schema = CASE name
           WHEN 'requirement.create' THEN jsonb_build_object(
               'type', 'object',
               'x-write', true,
               'properties', jsonb_build_object(
                   'title', jsonb_build_object('type', 'string', 'description', '需求点标题'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'project_id', jsonb_build_object('type', 'integer', 'description', '目标项目 id（会话/令牌带项目时由平台带入，无需手填）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'body', jsonb_build_object('type', 'string', 'description', '需求点正文（可选）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'document_id', jsonb_build_object('type', 'integer', 'description', '来源文档 id（可选）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'acceptanceCriteria', jsonb_build_object('type', 'string', 'description', '验收标准（可选）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'chapter', jsonb_build_object('type', 'string', 'description', '所属章节（可选）')),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
               'required', jsonb_build_array('title'))
           ELSE jsonb_build_object(
               'type', 'object',
               'x-write', true,
               'properties', jsonb_build_object(
                   'requirementId', jsonb_build_object('type', 'integer', 'description', '目标需求点 id'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'baseVersion', jsonb_build_object('type', 'integer', 'description', '本次修改所基于的需求版本（乐观锁锚，防止覆盖他人改动）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'id', jsonb_build_object('type', 'integer', 'description', '目标需求点 id（接口路径占位，与 requirementId 同值）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'title', jsonb_build_object('type', 'string', 'description', '新标题（可选）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'body', jsonb_build_object('type', 'string', 'description', '新正文（可选）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'acceptanceCriteria', jsonb_build_object('type', 'string', 'description', '验收标准（可选）'),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
                   'chapter', jsonb_build_object('type', 'string', 'description', '所属章节（可选）')),  -- no-cjk-keep: tool schema description (model-facing text, zh-first)
               'required', jsonb_build_array('requirementId', 'baseVersion'))
       END,
       updated_at = now()
 WHERE name IN ('requirement.create', 'requirement.update')
   AND project_id IS NULL
   AND (exec_spec ->> 'intent') IS NULL;

-- The list-capabilities tool shipped a parameter map without a required array;
-- the runtime definition contract requires the key to exist (an empty array is
-- the honest answer for a list door with no mandatory argument).
UPDATE tp_tool
   SET input_schema = jsonb_set(input_schema, '{required}', '[]'::jsonb, true),
       updated_at = now()
 WHERE name = 'list_capabilities'
   AND input_schema IS NOT NULL
   AND NOT (input_schema ? 'required');
