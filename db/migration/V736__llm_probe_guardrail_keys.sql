-- Draft model-config trial-run guardrails (config-test face, core leg): two hot keys.
-- The config dialog's test button asks the provider directly before saving,
-- so both numbers bound a human-clicked experiment, not an inference hop.
-- probe timeout: whole-call budget waiting for the provider's reply;
-- R56 named exemption (trial-probe adjudication doc in docs/change-eval
-- plus a registered entry in tools/config_default_contract_gate.py for the matching forward
-- literal) — a manual trial probe is not a model-request chain, the 60s
-- factory value is the named decision of that adjudication.
-- max per minute: per-operator budget; over-budget clicks are refused with a
-- wait-and-retry guidance line, so a stuck dialog cannot burn provider quota.
-- Idempotent replay: existing rows (a user who tuned the value) are never
-- overwritten; re-running this file changes nothing.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('llm.probe.timeout-seconds', '60', '系统', 'int', 0, '大模型配置试跑的单次调用总预算（秒），点击「测试」后等待模型回包的上限；默认 60，取值 1-600，保存后立即生效'),
('llm.probe.max-per-minute', '6', '系统', 'int', 0, '每个操作人每分钟允许的大模型试跑次数，超出会被拒绝并提示稍后重试；默认 6，取值 1-60，保存后立即生效')
ON CONFLICT (config_key) DO NOTHING;
