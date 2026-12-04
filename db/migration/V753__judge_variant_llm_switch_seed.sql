-- V753: factory seed for the model-driven variant-expansion switches (R32:
-- AI-driven features ship enabled; only an explicit 0/false closes one, and a
-- missing row keeps the strategy ON. The face refusal names both the key and
-- the settings page, so the reopen entry is always stated.
-- Replay-safe: ON CONFLICT DO NOTHING preserves operator-tuned values.
-- no-cjk-keep: factory seed user-visible copy is business content data (R79 exempt family).
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.judge.variant.synonym-rewrite.enabled', 'true', '系统', 'bool', 0,
     '评测集变体扩题·同义改写开关（默认开启；关闭后发起同义改写扩展会被拒绝并提示本参数名，在系统设置-参数配置重新开启即时生效，无需重启）'),
    ('ai.judge.variant.multi-language.enabled', 'true', '系统', 'bool', 0,
     '评测集变体扩题·多语言开关（默认开启；关闭后发起多语言变体扩展会被拒绝并提示本参数名，在系统设置-参数配置重新开启即时生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
