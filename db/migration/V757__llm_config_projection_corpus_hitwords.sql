-- YK batch follow-up (r702 triage, window red B3): the first dialog turn
-- searched the catalog with the literal shape the user wrote (the utterance
-- says llmConfigId=..., a bound-model phrasing), but the projection row's
-- curated corpus carries only the shorter llmConfig variant. Matching is
-- corpus-contains-needle, so the longer literal missed and the model spent an
-- extra search round before selecting the read tool.
-- The r702 probe confirmed the corpus column IS consumed (ApiAccessServiceImpl
-- matches + ApiAccessCatalogRelevance), so the fix stays on the data side:
-- append the missing hit words to rows that do not carry them yet. Operator
-- curated values stay untouched; the update is replay-idempotent.
--
-- Flyway is not wired in this project: apply manually to the target database
-- (DBA path in production), then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.
UPDATE tp_ai_api_access_governance
   SET search_terms = concat(search_terms,
        ',llmConfigId,llm_config_id,配置id,绑定模型,绑定的模型,关键模型,模型参数,关键参数'), -- no-cjk-keep: zh synonym corpus data (catalog matcher input)
       updated_at = now()
 WHERE endpoint_key = 'GET /internal/llm-configs/{id}/projection'
   AND coalesce(search_terms, '') NOT LIKE '%llmConfigId%';
