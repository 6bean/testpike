-- Migration: persist the intake pre-review verdict on tp_test_case and seed
-- the two intake switches as hot-updatable keys.
-- pre_review_route records how a freshly generated case was routed at intake:
-- 0 = not pre-reviewed (no published rubric yet, or the check failed open),
-- 1 = judge signals agree, normal review queue, 2 = divergence detected,
-- priority manual review. Manual/imported rows keep the shipped default 0 and
-- are never re-graded retroactively. Reasons are stable machine codes joined
-- by commas; the UI renders them into readable wording per code.
-- The intake keys follow the existing config pattern: absent or dirty values
-- degrade to the shipped code default, changes take effect without restart,
-- and operator-adjusted values are never overwritten (ON CONFLICT DO NOTHING).
ALTER TABLE tp_test_case ADD COLUMN IF NOT EXISTS pre_review_route SMALLINT NOT NULL DEFAULT 0;
ALTER TABLE tp_test_case ADD COLUMN IF NOT EXISTS pre_review_reasons TEXT;
COMMENT ON COLUMN tp_test_case.pre_review_route IS 'Intake pre-review route of the case: 0 not reviewed (default), 1 normal review queue, 2 priority manual review; only AI-generated rows are evaluated at create time';
COMMENT ON COLUMN tp_test_case.pre_review_reasons IS 'Comma-separated machine-readable divergence codes behind pre_review_route; rendered as readable wording by the UI per code';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('judge.prereview.intake.enabled', '1', 'AI评测', 'int', 0, 'AI 生成用例入库时是否执行裁判预审（1=开启，默认；0=关闭，新用例保持未预审状态不影响入库；修改后立即生效，无需重启）'),
('judge.prereview.intake.rubric-domain', 'case', 'AI评测', 'string', 0, '预审采用的评分标准业务域（默认 case；取该域内最新的全量发布版本，无可用标准时用例记为未预审；修改后立即生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
