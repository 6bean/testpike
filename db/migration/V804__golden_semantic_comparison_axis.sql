-- Migration: semantic comparison axis on the golden pipeline verdict ledger.
--
-- Why this file exists:
--   The pipeline axis originally scored golden replays by normalized title
--   equality only. The first pinned pack (v3) showed the limit in practice:
--   the annotators wrote 10 titles and the pipeline produced 11 that said the
--   same things in different words, so the exact recall read 0.00 and the
--   verdict could never pass, no matter how good the pipeline was. Exact
--   equality keeps its audit value, but the pass line now rides a semantic
--   reading: annotation and output titles are embedded once and matched by
--   cosine at or above ai.behavior.golden-semantic-threshold.
--
-- What changes:
--   * three nullable rate columns next to the exact triple (same 0..100
--     percentage form, two decimals). NULL means the verdict was recorded on
--     the exact reading only -- pre-semantic history and runs where the
--     embedding route was unavailable. Both cases keep their meaning; nothing
--     backfills numbers that were never measured.
--   * one K8 key carrying the match threshold (default 0.82, interval
--     0.5-0.99, hot-reloaded per replay). Out-of-interval or unparseable
--     values fall back to the shipped default on the read side.
--
-- Red lines conserved: the exact columns keep byte-for-byte semantics, and
-- template-axis admission (the promotion gate) is untouched -- pipeline rows
-- never feed it.
--
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh (dual channel).

ALTER TABLE tp_ai_golden_drift_verdict
    ADD COLUMN IF NOT EXISTS semantic_recall_percent      NUMERIC(5,2),
    ADD COLUMN IF NOT EXISTS semantic_precision_percent   NUMERIC(5,2),
    ADD COLUMN IF NOT EXISTS semantic_hallucination_percent NUMERIC(5,2);

ALTER TABLE tp_ai_golden_drift_verdict
    DROP CONSTRAINT IF EXISTS ck_golden_drift_semantic_rates;

ALTER TABLE tp_ai_golden_drift_verdict
    ADD CONSTRAINT ck_golden_drift_semantic_rates CHECK (
        (semantic_recall_percent IS NULL AND semantic_precision_percent IS NULL
         AND semantic_hallucination_percent IS NULL)
        OR (semantic_recall_percent >= 0 AND semantic_recall_percent <= 100
            AND semantic_precision_percent >= 0 AND semantic_precision_percent <= 100
            AND semantic_hallucination_percent >= 0 AND semantic_hallucination_percent <= 100));

COMMENT ON COLUMN tp_ai_golden_drift_verdict.semantic_recall_percent IS 'pipeline 轴语义读法：标注标题被语义等价的产出标题覆盖的比例（嵌入余弦达到阈值即命中，百分比两位小数）；判定线走本列（ai.doc.recall-floor）。其余轴与旧版本判定为空';
COMMENT ON COLUMN tp_ai_golden_drift_verdict.semantic_precision_percent IS 'pipeline 轴语义读法：产出条目被语义等价的标注标题覆盖的比例（百分比两位小数）；其余轴与旧版本判定为空';
COMMENT ON COLUMN tp_ai_golden_drift_verdict.semantic_hallucination_percent IS 'pipeline 轴语义读法：产出条目缺有效证据锚的比例（与精确读法同一锚口径，百分比两位小数）；其余轴与旧版本判定为空';
COMMENT ON COLUMN tp_ai_golden_drift_verdict.drift_percent_pp IS 'template/route/head 轴=漂移率；pipeline 轴=金标未覆盖率（100-判定所用召回率），有语义读法时按语义召回计算，精确列仍留原值供审计';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.behavior.golden-semantic-threshold', '0.82', '系统', 'string', 0, '流水线黄金样本语义比对阈值（默认 0.82，允许 0.5~0.99）：标注标题与产出标题的嵌入余弦达到该值即视为同一内容。调高判定更严格，调低更宽松；保存即生效，下次回放使用新值。嵌入服务不可用时整条回退精确比对，并在判定备注中注明。')
ON CONFLICT (config_key) DO NOTHING;
