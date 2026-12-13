-- R87-C: retire the honest-marking rule switch.
-- A draft that admits steps without truth backing is now always clamped
-- below the top level and always prompted with the marking discipline: the
-- off branch restored the legacy shape where an unbacked case could persist
-- as fully grounded, which misstates confidence to the reviewer. Residual
-- rows cannot flip it back (behaviour probes + a module reader scan pin it).
-- The prompt-clause text itself is requirement content and stays untouched.
-- Flyway is not wired in this project: apply manually (DBA path), then
-- regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.
DELETE FROM tp_sys_config WHERE config_key='ai.gen.no-truth-honest-mark.enabled';
