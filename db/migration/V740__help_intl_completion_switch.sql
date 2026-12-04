-- AI help-content language completion switch (design ruling R82): one hot
-- key gates the read-side completion channel that turns missing-language help
-- chapters into target-language rows translated from the authoritative Chinese
-- corpus through ai-service. AI-driven features ship switched on (factory
-- default '1'); when off, help reads for an uncovered language are refused with
-- a guidance line naming this page and key — never a silent fallback to a
-- different language.
-- Replay-safe by construction: ON CONFLICT DO NOTHING never overwrites a row
-- an operator tuned, so running this version twice changes nothing.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.help.intl-completion', '1', '系统', 'int', 0, '帮助文档语言补全开关：界面切换到某语言后，若该功能域缺少对应语言章节，系统以中文权威章节为源调用大模型翻译生成并写回（已生成的命中即复用，不重复翻译）。默认开启；关闭后打开未覆盖语言的帮助会提示补全未开启，不会显示其它语言内容') -- no-cjk-keep: user-visible zh-first config seed (business content data)
ON CONFLICT (config_key) DO NOTHING;
