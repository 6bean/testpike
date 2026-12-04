-- Prototype pictures into the step-generation context: three hot keys.
-- Factory posture is "on" so an installation with confirmed prototype pictures
-- works out of the box; the picture cards ride the built-in stage-2 prompt
-- tail (page structure, controls, field-validation hints) so generated steps
-- match what the prototypes show. topK is the per-requirement card ceiling
-- and max-chars the card budget — over budget drops whole cards with one
-- honest truncation line, never a half card.
-- Idempotent replay: existing rows (a user who tuned the value) are never
-- overwritten; re-running this file changes nothing.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.gen.prototype-images.enabled', 'true', '系统', 'bool', 0, '生成用例步骤时是否参考本需求已确认的原型图摘要（页面结构、控件、字段校验提示）；关闭后步骤仅按文本需求生成，原型图中的字段与校验提示不参与，保存后立即生效'),
('ai.gen.prototype-images.top-k', '3', '系统', 'int', 0, '每次步骤生成最多参考的原型图张数，取置信度最高的前若干张；调大上下文更长、令牌消耗更高，保存后立即生效'),
('ai.gen.prototype-images.max-chars', '1200', '系统', 'int', 0, '原型图摘要注入步骤生成的字符预算，超出预算的整卡不注入（不会被截半）；调大更接近全量但令牌更高，保存后立即生效')
ON CONFLICT (config_key) DO NOTHING;
