-- R87-C: retire the faithfulness-gate master switch.
-- Every generation run is checked for faithfulness from now on: the off
-- branch existed only to skip the audit, and a residual row restoring that
-- skip was retired with the switch (behaviour probes + a module reader scan
-- pin it). The shared regeneration budget key ai.gen.fidelity-recheck-rounds
-- stays a hot operator control. Flyway is not wired in this project: apply
-- manually (DBA path), then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.
DELETE FROM tp_sys_config WHERE config_key='ai.gen.fidelity-gate.enabled';
