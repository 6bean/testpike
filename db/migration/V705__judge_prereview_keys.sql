-- Migration: seed the judge pre-review gate bands as hot-updatable keys.
-- The gate flags AI-generated cases whose judge signals disagree (rule vs
-- rubric gap, dimension spread) or whose final score sits borderline to the
-- pass line, so a human reviews the uncertain ones first. It never approves
-- and never rejects; the confirmation door is untouched. The pass line is not
-- re-seeded here on purpose: the gate reads the existing
-- judge.calibration.pass-threshold row, keeping one threshold source.
-- Existing installs pick the bands up on upgrade; operator-adjusted values
-- are never overwritten (DO NOTHING).
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('judge.prereview.consensus-band', '10', 'AI评测', 'int', 0, '预审共识带（分差）：规则分与评分维度均值的差、或维度最高分与最低分的差超过该值时，该用例标为优先人工核对；有效范围 0~100，越界或脏值回退默认 10，修改后立即生效'),
('judge.prereview.boundary-margin', '5', 'AI评测', 'int', 0, '预审临界带（分）：用例合成分与合格线（judge.calibration.pass-threshold）的距离不超过该值时，标为优先人工核对；有效范围 0~100，越界或脏值回退默认 5，修改后立即生效')
ON CONFLICT (config_key) DO NOTHING;
