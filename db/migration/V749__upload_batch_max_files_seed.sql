-- Batch document upload per-request file-count ceiling (hot-updatable).
-- The admin batch endpoint reads this key per request: a missing or invalid
-- value falls back to the shipped default 50 and is logged, never fatal.
-- Rejected batches name this key in the error so administrators know exactly
-- which knob to adjust (System Settings -> Config Center).
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('upload.batch.max-files', '50', '系统', 'int', 0, '一次批量上传文档允许的最大文件数（默认 50，允许 1~500；越界或非法值回退默认值，热更即时生效。超限时整批被拒并提示本键名）')  -- no-cjk-keep: shipped seed screen text (config-center description, zh-first locale track)
ON CONFLICT (config_key) DO NOTHING;
