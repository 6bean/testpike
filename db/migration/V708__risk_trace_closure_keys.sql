-- Migration: seed the risk-trace closure knobs as hot-updatable keys.
-- The change-driven selector reads its hop budget and its failure-rate
-- look-back from these rows instead of constants: a deeper closure costs
-- ledger queries per run, a longer window blurs "recent" failure behaviour,
-- so both must be tunable per installation without a rebuild. Dirty or
-- out-of-range values fall back to the defaults below; operator-adjusted
-- values are never overwritten (DO NOTHING), keeping the upgrade replay
-- idempotent and the first-install seed on the same source of truth.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('exec.trace.max-hops', '3', '系统', 'int', 0, '追溯闭包跳数上限：从变更对象沿影响账与覆盖矩阵向下最多传递的层数；有效范围 1~6，越界或脏值回退默认 3，修改后立即生效'),
('exec.stats.window-days', '30', '系统', 'int', 0, '选测失败率统计窗口（天）：仅该窗口内已完成（通过/失败）的执行记录参与历史失败率加权；有效范围 1~365，越界或脏值回退默认 30，修改后立即生效')
ON CONFLICT (config_key) DO NOTHING;
