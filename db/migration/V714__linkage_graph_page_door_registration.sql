-- Opens the paged knowledge-graph read to the dialogue pass-through door. The
-- endpoint carries an explicit project anchor (projectId is a required query
-- parameter) and the core door itself compares it against the owning project
-- resolved from the origin object row, refusing a mismatch by naming both
-- projects and the way to redo the query, so the conversation answer is
-- scoped exactly like the page's own graph view. Facet groups travel paged
-- with full counts, keeping one dialogue answer bounded instead of dumping
-- the whole reach set. The anchor-less full-graph route stays out of this
-- registration on purpose: without a project anchor it remains fail-closed.
--
-- Flyway is not wired in this project: apply manually to the target database
-- (DBA path in production), then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.

INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/linkage-impacts/graph/page', 1, 1,
     '按项目读取某个已保存对象的跨表波及清单（分页）：输入对象类型 upstream_type（case/requirement/api_spec/web_element/defect）、对象行号 upstream_id 与所属项目 project_id，一次返回它波及的需求、用例、页面元素、历史缺陷四组清单，每组按 page/page_size 取窗并携带全量条数。项目与对象不匹配时会被拒绝并提示该对象的实际所属项目。问「改这个接口/需求会影响哪些用例、关联了哪些缺陷」用本条目。',
     NULL)
ON CONFLICT (endpoint_key) DO NOTHING;
