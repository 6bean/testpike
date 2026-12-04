-- Adaptive ceiling of the pre-submit enumeration window: the browser raises
-- the fan-out with the number of requirement rows and stops at this bound.
-- Base width stays the existing ai.gen.scenario-preview.concurrency row; this
-- row only widens the window when a plan has many rows. Factory value 8 is the
-- fan-out that measured zero throttling at 30 rows in the large-payload
-- concurrency probe; write-side range 1..16 is pinned in ConfigServiceImpl and
-- an out-of-range read falls back to the default in AiBatchServiceImpl (the
-- effective ceiling is lifted to at least the base width).
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.gen.scenario-preview.concurrency-max', '8', '系统', 'int', 0,
     '场景枚举提交前的并行行宽上限（默认 8，可在 1~16 间调整；需求点行数越多并行越宽，模型供应方限流时调小；修改即时生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
