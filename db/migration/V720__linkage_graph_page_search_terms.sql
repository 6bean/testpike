-- Completes the search corpus for the paged knowledge-graph read door. The
-- earlier registration row carried a description but no keyword list, so the
-- dialogue catalog could not route questions like "which cases ripple from
-- this interface" to this entry; the corpus gate now counts one empty-terms
-- reachable row against its zero baseline.
--
-- Terms mix the business words users actually type with the endpoint's own
-- naming so both match styles hit. The guard only fills empty values, so an
-- operator-edited row is never overwritten and re-running this version is a
-- no-op (same-version upgrade safety).
--
-- Flyway is not wired in this project: apply manually to the target database
-- (DBA path in production), then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.

UPDATE tp_ai_api_access_governance
   SET search_terms = '波及清单,知识图谱,影响哪些用例,跨表波及,关联缺陷,linkage-impacts,graph-impact,ripple',
       updated_at = now()
 WHERE endpoint_key = 'GET /internal/linkage-impacts/graph/page'
   AND coalesce(search_terms, '') = '';
