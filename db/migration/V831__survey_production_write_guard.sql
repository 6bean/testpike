-- Migration: production write guard for page surveys.
-- A page survey may now send POST/PUT/PATCH/DELETE. Against a domain on the
-- production list that is a state-changing request, so it stays blocked by
-- default: the family master key below must be on AND every single request
-- must carry its own confirmation. Factory value is off, which keeps the
-- previous read-only posture for existing installs; non-production targets and
-- read (GET) requests are not affected by this key.
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('element.survey.allow-prod-write', 'false', '系统', 'bool', 0,
 '是否允许对生产域名发起写型测绘请求（POST/PUT/PATCH/DELETE，默认关闭）：关闭时命中生产域名名单的写型测绘会被拦下并提示命中的域名与开关名称；开启后仍需在每次提交时勾选逐次确认，只读（GET）测绘与非生产域名不受影响。')
ON CONFLICT (config_key) DO NOTHING;
