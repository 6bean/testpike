-- R87-C: retire the pre-send redaction door switch.
-- With the door off, a payload carrying a credential or identity form was
-- refused outright (dead send path) while a clean payload bypassed masking:
-- the off shape served no legible user scenario, so masking is now
-- unconditional. No reader consults this key anymore (the L2 retirement
-- probe in RedactGateTest pins the never-read shape).
-- Flyway is not wired in this project: apply manually (DBA path), then
-- regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.
DELETE FROM tp_sys_config WHERE config_key='ai.llm.redact-enabled';
