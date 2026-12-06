-- Migration: hot cap of the closest-key hint on missing reference refusals.
-- Both server save/dispatch gates and the executor layer read this cap
-- (the executor receives it through the dispatch carrier), so one row tunes
-- both layers. The read side falls back to the factory default when the row
-- is absent or out of range, so an unapplied migration narrows the hint
-- instead of breaking the refusal.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ref.suggest.max-candidates', '3', '系统', 'int', 0, '引用缺键提示中最接近的已有键条数（默认 3；可设 0~50，0=只提示配置入口路径，保存即生效）')
ON CONFLICT (config_key) DO NOTHING;
