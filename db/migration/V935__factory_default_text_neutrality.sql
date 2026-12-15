-- Migration V935: factory-visible default text neutrality cleanup (iron rule
-- R100, 2026-12-15 user ruling): seeded/config rows must not carry
-- environment-bound facts (a personal gateway product name, a vendor brand in
-- the prose, or a width number that duplicates the embedding_dimension
-- column). Each statement is guarded by the exact legacy description, so rows
-- an admin edited afterwards are never touched (R93 protection holds), and a
-- replay is a zero-write no-op.
-- Flyway is not wired: apply manually to the target database, then regenerate
-- db/schema-init.sql with tools/ops/gen_schema_init.sh.

-- 1) the shipped factory embedding row description (baked the frozen width
--    into prose and named a gateway deployment).
UPDATE tp_llm_config
SET description = '默认向量模型：端点与密钥取装机配置；向量维度以本行配置为准，更换向量模型或调整维度后需在「知识库台账」执行「重建向量」全量重灌，否则检索会被维度校验拒绝',
    updated_at = CURRENT_TIMESTAMP
WHERE description = '系统默认向量模型：经 OpenAI 兼容网关调用，输出 1536 维向量；更换向量模型需按页面提示重建向量表，否则检索会因维度不一致被拒绝'; -- no-cjk-keep: exact legacy factory copy, match guard; seed-neutrality-keep: guard predicate quotes the retired copy on purpose, it is never shipped default text

-- 2) the dev-baseline embedding row that carried the operator's personal
--    gateway stack in the default description (filed as a defect 2026-12-15).
UPDATE tp_llm_config
SET description = '默认向量模型：端点与密钥取装机配置；向量维度以本行配置为准，更换向量模型或调整维度后需在「知识库台账」执行「重建向量」全量重灌，否则检索会被维度校验拒绝',
    updated_at = CURRENT_TIMESTAMP
WHERE description = '默认向量模型（2048 维）：经 LiteLLM 网关调用豆包视觉向量模型，文本走标准 embeddings 端点；向量表维度 2048，若换用其它维度模型需重建向量表'; -- no-cjk-keep: exact legacy incident copy, match guard; seed-neutrality-keep: guard predicate quotes the retired copy on purpose, it is never shipped default text
