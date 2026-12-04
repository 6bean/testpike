-- Adaptive multi-round case generation: round cap, early stop on a flat round,
-- and the per-batch cost ceiling. Factory values keep the designed defaults so
-- an installation without these rows behaves exactly like the code fallbacks.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
VALUES
('ai.gen.adaptive.max-rounds',      '3',    '系统', 'int',  0, '自适应多轮生成轮次上限（默认 3，范围 1-6；每轮按目标实际应答推进，达到上限即结束本批并说明轮次已用尽；修改即时生效，无需重启）'),
('ai.gen.adaptive.stop-on-flat',    'true', '系统', 'bool', 0, '自适应多轮生成早停开关（默认开；某一轮没有新增覆盖即停止本轮批次并记录连续无新增轮数，关闭则跑满轮次上限；修改即时生效，无需重启）'),
('ai.gen.adaptive.round-budget-cents', '0', '系统', 'int',  0, '自适应多轮生成每批成本上限（单位分，默认 0=沿用项目月度预算；达到上限即停止该批次并在过程事件中说明，修改即时生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
