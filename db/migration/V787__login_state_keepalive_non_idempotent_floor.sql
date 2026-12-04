-- Migration: cadence floor for non-idempotent keep-alive verbs.
-- A keep-alive round may now replay a POST/PUT (refresh endpoint, form login,
-- heartbeat write). Repeating a write against the target on a tight cadence
-- could execute the action again, so the operator's interval may not fall
-- below this floor for those verbs; GET is unaffected.
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('session.keepalive.non-idempotent-floor-minutes', '30', '系统', 'int', 0,
     '请求方式为 POST/PUT 时的保活间隔下限（分钟，可设 5~1440，默认 30；低于该值的设置在开启保活时会被拒绝并说明原因，GET 不受影响）')
ON CONFLICT (config_key) DO NOTHING;
