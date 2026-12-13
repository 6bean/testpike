-- Corpus backfill for the catalog matcher (follows the V852 guarded-UPDATE shape).
--
-- The batch tail-window, batch verdict, document detail, knowledge search and
-- report-center endpoints were registered as reachable governance rows without
-- reader-facing wording, so the catalog corpus gate reported desc-empty 0 -> 5
-- and terms-empty 0 -> 7. This pass fills every affected row. Values are data
-- (user vocabulary from the on-screen page names); comments stay English.
--
-- Guard: only the empty column of each row is rewritten, so a replay never
-- overwrites curated wording and a re-run is a no-op.
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
   SET ai_desc = '按项目范围查看执行批次的最近执行记录（滑动窗口逐条回看结果与进度，项目由会话自动带入，无需手填）', updated_at = now() -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/batches/{id}/process-runs' AND coalesce(ai_desc, '') = '';
UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
   SET search_terms = '执行批次,执行记录,滑动窗口,过程事件,进度,process-runs', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/batches/{id}/process-runs' AND coalesce(search_terms, '') = '';

UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
   SET ai_desc = '按项目范围查看执行批次的通过判定结果（通过/失败/跳过计数、通过率与门禁结论，项目由会话自动带入，无需手填）', updated_at = now() -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/batches/{id}/verdict' AND coalesce(ai_desc, '') = '';
UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
   SET search_terms = '执行批次,判定结果,通过率,门禁,verdict', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/batches/{id}/verdict' AND coalesce(search_terms, '') = '';

UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
   SET search_terms = '文档集,文档详情,原文内容,分块,documents', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/documents/{id}' AND coalesce(search_terms, '') = '';

UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
   SET search_terms = '知识库,知识检索,检索召回,知识文档,knowledge,search', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/knowledge/search' AND coalesce(search_terms, '') = '';

UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
   SET ai_desc = '按项目范围查看报告中心的报告列表（按类型、范围与周期筛选并分页，项目由会话自动带入，无需手填）', updated_at = now() -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/report-center' AND coalesce(ai_desc, '') = '';
UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
   SET search_terms = '报告中心,报告列表,周期报告,报表,report-center', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/report-center' AND coalesce(search_terms, '') = '';

UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
   SET ai_desc = '按项目范围查看报告中心的单条报告正文与覆盖数字（项目由会话自动带入，无需手填）', updated_at = now() -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/report-center/{id}' AND coalesce(ai_desc, '') = '';
UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
   SET search_terms = '报告中心,报告详情,覆盖数字,正文,report-center', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/report-center/{id}' AND coalesce(search_terms, '') = '';

UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
   SET ai_desc = '按项目范围查看项目集总览看板（区间内各项目通过率与汇总数字，项目由会话自动带入，无需手填）', updated_at = now() -- no-cjk-keep: reader-facing catalog wording is user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/report-center/program-overview' AND coalesce(ai_desc, '') = '';
UPDATE tp_ai_api_access_governance -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
   SET search_terms = '报告中心,项目集总览,通过率,汇总看板,program-overview', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/report-center/program-overview' AND coalesce(search_terms, '') = '';
