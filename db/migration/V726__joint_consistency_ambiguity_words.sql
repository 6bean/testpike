-- Joint-run consistency scan for document-set extraction (second-round
-- extension of the prototype multimodal ruling): one hot-reload key holds
-- the wording list that marks a requirement point as non-testable, so the
-- preview can offer the one-click rewrite entry. Factory default ships the
-- curated list; a blank or missing value falls back to the same list, so
-- the scan never goes blind. Single-document extraction never reads it.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.doc.ambiguity.words', '友好,快速,方便,尽量,合理,及时,良好,流畅,简洁,美观,易用,高效,明显,适当,必要时,尽快,较快,较高', '系统', 'string', 0,
 '文档集联合提取时判定「表述不可测试」的词表，逗号分隔；命中的需求点会带上标注，便于改写为可验证的表述；留空时使用出厂词表，保存后立即生效')
ON CONFLICT (config_key) DO NOTHING;
