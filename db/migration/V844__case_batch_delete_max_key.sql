-- Ceiling for one batch delete call on the test case list. The admin batch
-- delete endpoint reads this key hot on every request; a blank, non-numeric or
-- non-positive stored value falls back to the shipped default so a typo can
-- never wedge deletion shut. Seeded here so the key is visible and editable in
-- System Settings -> Config Center instead of living as a code-only default.
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('case.batch-delete.max-ids', '200', '用例', 'int', 0, -- no-cjk-keep: config seed data (group label shown on the settings page, zh-first)
     '用例批量删除单次上限（默认 200；一次勾选超过该数会被整批拒绝并提示当前数与上限，调大即放宽，调小即收紧）') -- no-cjk-keep: config centre seed description is user-facing text
ON CONFLICT (config_key) DO NOTHING;
