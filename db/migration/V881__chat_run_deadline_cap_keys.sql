-- Chat-run bounded-terminal caps: per-hop read bound + whole-turn deadline.
--
-- Why these keys exist:
--   A dialog turn whose provider keeps the stream alive with silent drip
--   frames resets every inter-line idle guard, and the JDK request timeout
--   stops at the response headers, so the body segment was never capped: a
--   wedged turn stayed open ~2h with no terminal frame and no error log.
--   ai.chat.run.hop-read-timeout-seconds bounds one provider round (floor
--   800s per the chain-wide LLM minimum, a smaller value is clamped up);
--   ai.chat.run.total-deadline-seconds caps the whole turn and its breach
--   lands the honest terminal state (refusal frame + sealed message row).
--   Both hot-reload through the same K8 channel as the existing ai.* keys.
--
-- Idempotent via ON CONFLICT DO NOTHING (re-run safe).
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.chat.run.hop-read-timeout-seconds', '800', '系统', 'int', 0,
     '对话单跳读超时上限（秒，默认 800，允许 800-3600；一次模型调用的读边界，低于 800 的取值按 800 执行）'),
    ('ai.chat.run.total-deadline-seconds', '900', '系统', 'int', 0,
     '对话整轮时长上限（秒，默认 900，允许 120-7200；超过后本轮按超时诚实收尾：落失败终态并提示原因，取值越界自动收敛到允许区间）')
ON CONFLICT (config_key) DO NOTHING;
