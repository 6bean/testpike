-- Factory hot key for the API-test run tail (single-interface runs and
-- collection runs share the registered kind apitest-run):
--   * apitest.run.history-frame-cap -- how many process frames ONE run stream
--     keeps in the ledger before the sweeper evicts the oldest (factory 400,
--     allowed 100~4000; read fresh every sweep round). The retention sentence
--     the run tail drawer shows to operators quotes this key.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('apitest.run.history-frame-cap', '400', '接口测试', 'int', 0, -- no-cjk-keep: config seed data (group label shown on the settings page, zh-first)
     '一次运行的执行过程记录保留条数（默认 400，可设 100~4000；超出上限的最旧记录自动清除，修改即时生效）') -- no-cjk-keep: config seed data (operator-facing description, zh-first)
ON CONFLICT (config_key) DO NOTHING;
