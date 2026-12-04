-- Heartbeat cadence of a waiting hop in a collection run: while one hop sits
-- with the executor the collection stream would otherwise stay silent between
-- two hop frames, and the tail could not tell "still running" from "stalled".
-- The publisher writes at most one frame per this interval (seconds) per set.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('apitest.run.heartbeat-seconds', '15', '接口测试', 'int', 0, -- no-cjk-keep: config seed data (group label shown on the settings page, zh-first)
     '集合运行等待执行器时进度记录的间隔秒数（默认 15，可设 2~300；两次进度记录至少间隔这么久，出现结果后自动继续，修改即时生效）') -- no-cjk-keep: config seed data (operator-facing description, zh-first)
ON CONFLICT (config_key) DO NOTHING;

-- The viewer level column is a closed set; an end-of-stream mark gains its own
-- value so the tail door can seal a stream that ended as expected without
-- borrowing the failure level.
COMMENT ON COLUMN tp_ai_task_event.level IS 'Viewer filter level, closed set: thinking (visible reasoning summary) / step (pipeline milestone) / terminal (stream ended as expected) / error (failure cause)';
