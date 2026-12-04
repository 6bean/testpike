-- Catalog corpus follow-up for the model-config projection row.
-- The governance row shipped without curated search_terms, which is a
-- terms-empty ratchet breach on the retrieval corpus (CC batch gate): users
-- the entry could not be recalled by user-vocabulary synonyms.
-- Conditional write keeps replay idempotent and never overwrites a curated value.
--
-- Flyway is not wired in this project: apply manually to the target database (DBA path in
-- production), then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_ai_api_access_governance
   SET search_terms = '大模型配置,模型配置,模型绑定,配置详情,只读投影,llm-config,llmConfig,projection,provider,model', -- no-cjk-keep: zh synonym corpus data (catalog matcher input)
       updated_at = now()
 WHERE endpoint_key = 'GET /internal/llm-configs/{id}/projection'
   AND coalesce(search_terms, '') = '';
