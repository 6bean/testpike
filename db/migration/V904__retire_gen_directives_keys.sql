-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the two case-generation behaviour-directive governance rows are retired. The
-- stage-1 head now rides the shared always-on door of the behaviour-kernel
-- assembly and the enumeration face the shared always-on recall door, so the
-- "gate closed, directive never read" shapes left with the keys; the
-- honest-degradation shapes stay. Old deployments converge via this replay;
-- fresh installs get the rows removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.gen.scenario-recall-directive.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.gen.stage1-directives.enabled';
