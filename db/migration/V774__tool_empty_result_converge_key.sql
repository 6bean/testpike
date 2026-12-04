-- Empty-result convergence bar (dialog loop guard set ②): a dialog turn whose
-- tool calls keep succeeding while returning no records stops scanning once
-- the streak reaches this bar - the tool list closes for the rest of the turn
-- and the answer names the entries already tried, the material that is
-- missing and the next step. Fresh read per run (hot update lands on the next
-- run, no restart). Absent or unreadable rows fall back to the shipped bar.
--
-- Flyway is not wired in this project: apply manually to the target database
-- (DBA path in production), then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.tool.empty-result-converge.max', '2', '系统', 'int', 0, '对话工具空结果收敛次数（默认 2，区间 1-10）：连续若干次工具结果无记录即停止继续查找并给出原因行（已试入口、缺什么材料、下一步）；数值越大查找轮次越多') ON CONFLICT (config_key) DO NOTHING; -- no-cjk-keep: zh config description seed (displayed field, locale-key migration pending)
