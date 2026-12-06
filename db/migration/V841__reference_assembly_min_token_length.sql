-- Migration: hot threshold of plain-token reference auto-assembly.
-- The assembly door reads this row through the cached configuration table;
-- when the row is absent or out of range the read side falls back to the
-- factory constant, so an unapplied migration only narrows the decoration
-- window instead of breaking the draft or save flow. The first-install
-- artifact lands with the next schema-init regeneration (single regenerator).
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('reference.assembly.min-token-length', '3', '系统', 'int', 0, '正文中的词被自动补全为规范引用的最小长度（默认 3；可设 0~64，0=不设长度门槛；保存即生效）')  -- no-cjk-keep: user-facing factory seed text rendered on the settings page (Chinese-first business data)
ON CONFLICT (config_key) DO NOTHING;
