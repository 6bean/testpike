-- Migration: request envelope for page surveys.
-- A page survey used to carry only a start URL, so anything but a plain GET
-- was out of reach: no method, no headers, no body, and no way to bind a
-- captured login state at dispatch time. The envelope judged by the survey
-- component now travels with the session row: request_method keeps the
-- whitelisted verb, request_envelope keeps the masked JSON (sensitive header
-- values and body fields already replaced at build time, never the raw
-- secret). Replay is safe (ADD COLUMN IF NOT EXISTS); existing sessions keep
-- GET with an empty envelope, which is exactly how they were dispatched.
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

ALTER TABLE tp_explore_session
    ADD COLUMN IF NOT EXISTS request_method   VARCHAR(8) NOT NULL DEFAULT 'GET',
    ADD COLUMN IF NOT EXISTS request_envelope JSONB;

COMMENT ON COLUMN tp_explore_session.request_method IS
    'HTTP method of the surveyed page request: GET, POST, PUT, PATCH or DELETE';
COMMENT ON COLUMN tp_explore_session.request_envelope IS
    'Masked request envelope (method, headers, body, login-state binding); sensitive values replaced at build time';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('element.survey.request-body-max-bytes', '262144', '系统', 'number', 0,
 '测绘请求体字节上限（默认 262144，即 256KB）：JSON 文档或表单序列化后的 UTF-8 字节数超过该值即拒绝提交，提示按原文与上限数字处理。调大允许更大的报文，调小限制更严格；保存即生效，下一次提交按新值判断。'),
('element.survey.request-headers-max', '30', '系统', 'number', 0,
 '测绘请求头条数上限（默认 30）：超过该条数即拒绝提交，提示按实际条数与上限处理。调大允许更多请求头，调小限制更严格；保存即生效，下一次提交按新值判断。')
ON CONFLICT (config_key) DO NOTHING;
