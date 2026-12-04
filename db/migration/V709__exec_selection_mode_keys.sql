-- Migration: seed the change-driven execution selector knobs as hot-updatable keys.
-- The risk selector reads its mode, budget percentage, score weights and night
-- window from these rows instead of constants: operators tune how aggressively
-- a CI/API trigger shrinks the run without a rebuild, and first installs keep
-- the historical all-cases behaviour because the mode defaults to full. Dirty
-- or out-of-range values fall back to the defaults below; operator-adjusted
-- values are never overwritten (DO NOTHING), keeping the upgrade replay
-- idempotent and the first-install seed on the same source of truth.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('exec.selection.mode', 'full', '系统', 'string', 0, '变更触发选测模式（full=全量执行所有受影响用例；risk-subset=按风险分只执行预算比例内的子集；night-full=白天走风险子集、夜间时段自动全量；其它或脏值按 full 处理；修改后立即生效，无需重启）'),
('exec.selection.subset-percent', '30', '系统', 'int', 0, '风险子集执行预算（百分比，有效范围 1~100，默认 30；子集模式下每次最多执行候选用例数×该比例的向上取整条；越界或脏值回退默认 30，修改后立即生效）'),
('exec.selection.hop-weight', '40', '系统', 'int', 0, '风险分权重：追溯跳数邻近度（有效范围 0~100，默认 40；离变更对象越近得分越高；三项权重全为 0 时整组回退默认 40/40/20，修改后立即生效）'),
('exec.selection.failure-weight', '40', '系统', 'int', 0, '风险分权重：历史失败率（有效范围 0~100，默认 40；统计窗口内失败占比越高得分越高；三项权重全为 0 时整组回退默认 40/40/20，修改后立即生效）'),
('exec.selection.defect-weight', '20', '系统', 'int', 0, '风险分权重：归属缺陷密度（有效范围 0~100，默认 20；在修缺陷数越多得分越高；三项权重全为 0 时整组回退默认 40/40/20，修改后立即生效）'),
('exec.selection.hop-decay-step', '15', '系统', 'int', 0, '跳数衰减步长（有效范围 0~50，默认 15；追溯闭包每多一跳，邻近度得分减去该分值；越界或脏值回退默认 15，修改后立即生效）'),
('exec.selection.defect-cap', '3', '系统', 'int', 0, '缺陷密度饱和数（有效范围 1~20，默认 3；在修缺陷达到该数量时密度得分封顶 100；越界或脏值回退默认 3，修改后立即生效）'),
('exec.selection.night-window', '22:00-06:00', '系统', 'string', 0, '夜间全量时段（格式 起始时间-结束时间，如 22:00-06:00，支持跨午夜；night-full 模式下触发时刻落在该时段内自动改跑全量；留空或格式非法按默认 22:00-06:00；修改后立即生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
