-- Picture fusion into the requirement-extraction context: three hot keys.
-- Factory posture is "on" so an installation with prototype pictures works
-- out of the box; topK and the per-chunk character budget decide how much of
-- each summary card rides the Map-round prompt, and over-budget cards
-- externalize to a citable [img#ID] anchor instead of cutting the text off.
-- Idempotent replay: existing rows (a user who tuned the value) are never
-- overwritten; re-running this file changes nothing.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.doc.image-digest.enabled', 'true', '系统', 'bool', 0, '需求点提取时是否把已生效的图文匹配摘要并入文本块上下文；关闭后仅按纯文本提取，原型图中的字段与校验提示不会参与生成，保存后立即生效'),
('ai.doc.image-digest.top-k', '3', '系统', 'int', 0, '每个文本块最多融合的原型图摘要张数，取置信度最高的前若干张；调大上下文更长、令牌消耗更高，保存后立即生效'),
('ai.doc.image-digest.max-chars', '1200', '系统', 'int', 0, '每个文本块融合摘要的字符预算，超出预算的图只保留可引用的编号标记、不注入摘要正文；调大更接近全量但令牌更高，保存后立即生效')
ON CONFLICT (config_key) DO NOTHING;
