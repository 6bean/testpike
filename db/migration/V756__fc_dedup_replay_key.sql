-- Same-call replay switch (dialog loop guard set ①): when a dialog turn asks
-- the exact same tool with the exact same arguments it already served
-- successfully in this run, the second ask is answered by replaying the first
-- result with a note instead of dispatching again — duplicate lookups stop
-- burning provider rounds. Fresh reads per run (hot update lands on the next
-- run, no restart). Ships enabled: replay only ever returns content this run
-- already produced, so answers never change and no provider call is added.
-- Only the explicit off spellings (0/false/off) switch replay off.
--
-- Flyway is not wired in this project: apply manually to the target database
-- (DBA path in production), then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.tool.fc-dedup.enabled', 'true', '系统', 'bool', 0, '对话工具同参回放开关（默认开）：本轮已成功执行过的同工具同参数调用，再次遇到时直接回放首次结果并注明，不再重复外呼；关闭后每次调用照常执行') ON CONFLICT (config_key) DO NOTHING; -- no-cjk-keep: zh config description seed (displayed field, locale-key migration pending)
