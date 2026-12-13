-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the two load-test behaviour-directive governance rows are retired. Both perf
-- legs now ride the shared always-on door of the behaviour-kernel assembly, so
-- the "gate closed, directive never read" shapes left with the keys; the
-- honest-degradation shapes stay. Point switches ai.perf.insight and
-- ai.perf.scenario-draft are untouched. Old deployments converge via this
-- replay; fresh installs get the rows removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.perf.scenario-draft-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.perf.insight-directives.enabled';
