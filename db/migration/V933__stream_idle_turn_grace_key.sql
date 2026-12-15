-- Seed the dialog silence-round grace budget (idle-overrun liveness window).
--
-- Why this row exists:
--   A multi-round tool answer can stay frame-silent longer than the idle
--   window while its run keeps journaling: the raw-wire probe recorded a
--   false "ask again" terminal at t+103s on a run that then continued for
--   thousands more frames and closed done. The admin SSE pump now asks the
--   core active-turn door before declaring a dead stream, and this key
--   bounds how long an open-but-silent round may still be waited on, so the
--   keep-waiting branch can never turn the timeout into an endless hang.
--   Hot-updatable from the config page; the write side guards the interval
--   in AiChatKeyRanges (no DB CHECK, service layer is the single source);
--   a missing row falls back to the same 600 inside the pump.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.chat.stream-idle-turn-grace-seconds', '600', '系统', 'int', 0, '对话静默轮次宽限秒数（默认 600；区间 10~3600，热更即生效；空闲超时判定后若本轮仍在进行则继续等待，超过该宽限才给出中断提示）') -- no-cjk-keep: config-page seed row, user-facing business text (same shape as V296), not code prose
ON CONFLICT (config_key) DO NOTHING;
