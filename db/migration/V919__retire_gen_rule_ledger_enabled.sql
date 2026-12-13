-- R87-C: retire the rule-ledger reconciliation switch.
-- With the door off, a rule stated in the requirement can silently vanish
-- from every generated case (the ledger is the only written-MISSING guard;
-- the fidelity gate guards written-WRONG). The reconciliation is therefore
-- unconditional on the generation face: no residual row can flip it back
-- (the wiring suite pins the residual-false shape and a module reader scan
-- names zero key reads). The rule-ledger behaviour itself is unchanged.
-- Flyway is not wired in this project: apply manually (DBA path), then
-- regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.
DELETE FROM tp_sys_config WHERE config_key='ai.gen.rule-ledger.enabled';
