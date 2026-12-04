-- Migration: pipeline quality axis on the golden verdict ledger.
-- The golden replay gate covered only the behavior-domain axes (template /
-- route / head). This widens the SAME ledger to the document pipeline
-- (material -> requirements -> cases): one recorded pipeline verdict stores
-- the recall, precision and hallucination (evidence-anchor-less) rates that a
-- deterministic server-side comparison produced between a project's pinned
-- golden annotation set and the pipeline output. Existing rows and the
-- promotion gate keep byte-for-byte semantics: the new rate columns are
-- nullable, and latestVerdict/requirePromotionAdmission still read only the
-- template axis, so pipeline rows never feed the behavior admission gate.
-- threshold_pp widens to 0..100 for storage only: the pipeline pass line is
-- derived from ai.doc.recall-floor (a 0..1 ratio), so the allowed miss in
-- percentage points can span the full 0..100 range. The behavior axes keep
-- their 1..50 guard server-side (GoldenDriftGate.parseThreshold), so the
-- admission semantics of the promotion gate never loosen.
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

ALTER TABLE tp_ai_golden_drift_verdict
    DROP CONSTRAINT IF EXISTS ck_golden_drift_kind;

ALTER TABLE tp_ai_golden_drift_verdict
    ADD CONSTRAINT ck_golden_drift_kind CHECK (comparison_kind IN ('template', 'route', 'head', 'pipeline'));

ALTER TABLE tp_ai_golden_drift_verdict
    DROP CONSTRAINT IF EXISTS ck_golden_drift_threshold;

ALTER TABLE tp_ai_golden_drift_verdict
    ADD CONSTRAINT ck_golden_drift_threshold CHECK (threshold_pp >= 0 AND threshold_pp <= 100);

ALTER TABLE tp_ai_golden_drift_verdict
    ADD COLUMN IF NOT EXISTS recall_percent      NUMERIC(5,2),
    ADD COLUMN IF NOT EXISTS precision_percent   NUMERIC(5,2),
    ADD COLUMN IF NOT EXISTS hallucination_percent NUMERIC(5,2);

ALTER TABLE tp_ai_golden_drift_verdict
    ADD CONSTRAINT ck_golden_drift_pipeline_rates CHECK (
        comparison_kind <> 'pipeline'
        OR (recall_percent IS NOT NULL AND precision_percent IS NOT NULL
            AND hallucination_percent IS NOT NULL
            AND recall_percent >= 0 AND recall_percent <= 100
            AND precision_percent >= 0 AND precision_percent <= 100
            AND hallucination_percent >= 0 AND hallucination_percent <= 100));

COMMENT ON COLUMN tp_ai_golden_drift_verdict.comparison_kind IS '对照轴：template=同模型双模板版本（晋升门只读此轴） route=同模板双模型路由行 head=装配段新旧头 pipeline=文档→需求→用例管线对金标集的确定性对账；非 template 轴时两侧主体记在 control_ref/candidate_ref，版本 id 记 0';
COMMENT ON COLUMN tp_ai_golden_drift_verdict.recall_percent IS 'pipeline 轴：金标需求/用例被管线产出的覆盖率（百分比两位小数，判定线=100-ai.doc.recall-floor×100）；其余轴为空';
COMMENT ON COLUMN tp_ai_golden_drift_verdict.precision_percent IS 'pipeline 轴：管线产出中命中金标的比例（百分比两位小数，金标未覆盖的合理新条目同样压低该值，账面如实呈现）；其余轴为空';
COMMENT ON COLUMN tp_ai_golden_drift_verdict.hallucination_percent IS 'pipeline 轴：产出条目缺有效证据锚的比例（百分比两位小数）；其余轴为空';
COMMENT ON COLUMN tp_ai_golden_drift_verdict.drift_percent_pp IS 'template/route/head 轴=漂移率；pipeline 轴=金标未覆盖率（100-召回率），两种语义按轴区分';
