-- Prototype conformance raw material into stage-2 generation: four hot keys.
-- Factory posture is "on": an installation whose requirements link confirmed
-- prototype pictures and whose pages have field-verified element rows produces
-- "prototype conformance" review cases out of the box. The segment carries the
-- component-list diff (prototype-only / measured-only), field-validation and
-- navigation material of each matched page; when no measured mapping exists it
-- degrades to an honest guidance line instead of an invented comparison.
-- top-cards caps the linked pictures consulted per requirement, max-rows caps
-- the confirmed element rows read for the measured baseline, and max-chars is
-- the injection budget — over-budget page blocks drop whole with one visible
-- truncation line, never a half block.
-- Idempotent replay: existing rows (a user who tuned the value) are never
-- overwritten; re-running this file changes nothing.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.gen.prototype-conformance.enabled', 'true', '系统', 'bool', 0, '生成用例时是否输出原型符合性核对原料（已挂原型图与实测页面元素逐页比对，组件差异/字段校验/导航三类）；关闭后不产出该类用例，保存后立即生效'),
('ai.gen.prototype-conformance.top-cards', '3', '系统', 'int', 0, '每个需求点参与比对的原型图张数，取置信度最高的前若干张；调大比对更全但上下文更长，取值1-10，保存后立即生效'),
('ai.gen.prototype-conformance.max-rows', '40', '系统', 'int', 0, '比对读取的已确认页面元素行数上限；超出上限的页面按未匹配处理并给出补测绘指引，取值1-200，保存后立即生效'),
('ai.gen.prototype-conformance.max-chars', '1600', '系统', 'int', 0, '符合性原料注入步骤生成的字符预算，超出预算的整页原料不注入（不会被截半）；调大更接近全量但令牌更高，取值200-8000，保存后立即生效')
ON CONFLICT (config_key) DO NOTHING;
