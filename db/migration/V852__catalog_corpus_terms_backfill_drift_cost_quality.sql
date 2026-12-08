-- Corpus backfill for the catalog matcher (follows the V659 direct-assign shape).
--
-- Governance rows registered by the golden-drift, cost, quality, tags, doc-sets,
-- linkage and web-element survey batches shipped with an empty synonym column,
-- so the catalog corpus gate reported terms-empty 0 -> 15. This pass fills every
-- reachable row that still has no synonyms. Words come from the on-screen
-- vocabulary already in the frontend locale (page names, dialog captions and
-- refusal wording); values are data (user vocabulary), comments stay English.
--
-- Guard: only rows whose synonym column is empty are rewritten, so a replay
-- never overwrites curated terms and a re-run is a no-op.
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_ai_api_access_governance
   SET search_terms = '金样包,标注包,行为回归,金标准集,golden-drift,golden-pack,latest', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/behavior/golden-drift/pack/latest' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '金样包,标注包列表,新建金样包,golden-drift,golden-packs', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/behavior/golden-drift/packs' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '金样包,黄金回放对照,回放监视,需要重放,pipeline-watch,golden-drift', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/behavior/golden-drift/pipeline-watch' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '成本中心,成本看板,生成成本闸,熔断,预算,cost,generation-gate', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/cost/generation-gate/{projectId}' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '成本中心,成本水位,预算用量,cost,water,waterLevel', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/cost/water/{projectId}' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '文档集,文档管理,文档集列表,doc-sets,docSets', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/doc-sets' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '联动影响,联动边,影响图谱,需求锚定,变更影响,linkage-impacts,grounding', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/linkage-impacts/graph/grounding' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '质量大盘,质量概览,质量洞察,quality,insight', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/quality/insight' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '质量大盘,质量管线,统计窗,quality,pipeline', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/quality/pipeline' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '标签字典,合规覆盖,合规取值,tags,compliance-coverage', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/tags/compliance-coverage' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '评测集,评测集标签,金标准标签,evaluation-sets,tags', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/tags/evaluation-sets/{setName}/{setVersion}/tags' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '页面元素库,测绘此页,试打,请求明细,survey,try-events', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/web-elements/survey/try/events/{eventId}/full' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '试打,测试轨迹,脱敏值揭示,审计读取,reveal,eventId', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/web-elements/survey/try/events/{eventId}/reveal' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '测绘此页,试打运行,运行记录,try-runs,survey', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/web-elements/survey/try-runs' AND coalesce(search_terms, '') = '';
UPDATE tp_ai_api_access_governance
   SET search_terms = '试打,过程事件,实时进度,尾窗,process-events,runToken', updated_at = now() -- no-cjk-keep: reader-facing catalog synonym values are user-vocabulary data, not code text
 WHERE endpoint_key = 'GET /internal/web-elements/survey/try/{runToken}/process-events' AND coalesce(search_terms, '') = '';
