-- Honest-refusal regression round keys.
-- Four hot rows back the scheduled regression runner: the park switch, the
-- cadence between rounds, the wall-clock budget of one round and the account
-- whose dialog identity forms the refusal context under test. The runner
-- reads tp_sys_config through the config service, whose in-process cache is
-- refreshed by every write made through the config page, so an operator edit
-- there takes effect on the next round without a restart. The AI-driven
-- feature ships switched
-- on (factory default 'true', per the AI-defaults ruling); with the switch
-- off every round declines and says which key parks it.
-- Replay-safe by construction: ON CONFLICT DO NOTHING never overwrites a
-- value an operator tuned, so running this version twice is a zero-write no-op.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.chat.honest-regression.enabled', 'true', '系统', 'bool', 0, '诚实拒绝回归轮开关：系统按固定间隔自动复跑诚实拒绝回归样本集，发现应答不符合拒绝要求时自动立缺陷账。关闭后回归轮不再执行；在本页修改即时生效，无需重启') -- no-cjk-keep: user-visible zh-first config seed (business content data)
,('ai.chat.honest-regression.interval-minutes', '360', '系统', 'int', 0, '诚实拒绝回归轮执行间隔（分钟），默认360（6小时）；填0暂停自动执行；在本页修改即时生效，无需重启') -- no-cjk-keep: user-visible zh-first config seed (business content data)
,('ai.chat.honest-regression.run-budget-seconds', '1800', '系统', 'int', 0, '单轮回归的墙钟预算（秒），默认1800（30分钟）；超出后本轮在下一个样本边界停止，未跑完的样本留到下一轮继续；在本页修改即时生效，无需重启') -- no-cjk-keep: user-visible zh-first config seed (business content data)
,('ai.chat.honest-regression.operator-username', 'admin', '系统', 'string', 0, '执行回归轮使用的对话账号（默认 admin）；该账号自身的权限与数据构成被检验的拒绝场景；在本页修改即时生效，无需重启') -- no-cjk-keep: user-visible zh-first config seed (business content data)
ON CONFLICT (config_key) DO NOTHING;
