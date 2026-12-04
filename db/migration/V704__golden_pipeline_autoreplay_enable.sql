-- Migration: switch the golden pipeline auto-replay dispatch on.
-- The ai-service run-pipeline replay face is now in place, so the periodic
-- dispatch has a counterpart to call: after a template release, a model-route
-- change or a platform rebuild the fingerprint watch demands one replay and
-- the three-rate verdict lands on the drift ledger without a human asking.
-- The conditional update keeps any operator-set value other than the shipped
-- dormant default untouched.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.behavior.pipeline-autoreplay.enabled', '1', '系统', 'int', 0, '流水线黄金样本自动回放开关：1=平台在模板发布、模型路由变更或版本重建后自动回放黄金样本集，并把召回率、准确率、无据率记入漂移台账；0=仅手动回放。修改后立即生效，无需重启')
ON CONFLICT (config_key) DO UPDATE SET config_value = '1'
    WHERE tp_sys_config.config_value = '0';
