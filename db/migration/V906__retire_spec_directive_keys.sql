-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the two spec-extraction behaviour-directive governance rows are retired.
-- Both spec legs (published-row assembly and the recall/granularity clause
-- blocks) now ride the shared always-on doors of the behaviour-kernel
-- assembly, so the "gate closed, directive never read" shapes left with the
-- keys; the honest-degradation shapes stay. ai.spec.grouped-intake.enabled is
-- untouched. Old deployments converge via this replay; fresh installs get the
-- rows removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.spec.recall-directive.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.spec.extract-directives.enabled';
