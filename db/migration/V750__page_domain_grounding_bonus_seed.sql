-- Page-anchor grounding bonus (YJ batch): ranking uplift for help chapters of
-- the asking page's own domain, applied deterministically on the retrieval
-- side. Hot-updatable; a missing or invalid value falls back to the shipped
-- default 0.5 and is logged, never fatal.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.ground.page-domain-bonus', '0.5', '系统', 'string', 0, '本页帮助章节的检索排序加成（默认 0.5，允许 0~2；设为 0 即关闭页面域优先，越界或非法值回退默认值，热更即时生效）')  -- no-cjk-keep: shipped seed screen text (config-center description, zh-first locale track)
ON CONFLICT (config_key) DO NOTHING;
