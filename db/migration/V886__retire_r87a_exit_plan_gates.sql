-- R87-A debt retirement (config_switch ledger, due 2026-12-08): the exit-plan
-- safety gates are unconditional code behaviour now, so their switch rows leave
-- the config table. Old deployments converge via this replay; fresh installs
-- get the rows removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key = 'tls.exit-plan.reject-insecure';
DELETE FROM tp_sys_config WHERE config_key = 'mock.exit-plan.forbid';
