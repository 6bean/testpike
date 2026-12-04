-- Pre-submit enumeration speed-up (XD batch): a batch submit enumerates one
-- scenario row per requirement point BEFORE the cost-confirm dialog, and the
-- browser now fans those rows out in a window instead of one at a time. The
-- window width rides the same batch defaults door (GET
-- /internal/ai-batches/limit → scenarioConcurrency) so the operator can raise
-- or lower the fan-out without a deployment. Factory value 3 = the top level
-- that measured zero throttling (429=0) in the large-payload concurrency
-- probe spectrum; range 1~8 is pinned write-side in ConfigServiceImpl and an
-- out-of-range read falls back to this default in AiBatchServiceImpl.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.gen.scenario-preview.concurrency', '3', '系统', 'int', 0,
     '批量生成提交前场景枚举的并行行宽（默认 3，可在 1~8 间调整；数值越大提交前枚举越快，模型供应方限流时调小即可；修改即时生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
