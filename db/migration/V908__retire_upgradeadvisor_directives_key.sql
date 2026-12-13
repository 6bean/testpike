-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the upgrade-advisor behaviour-directive governance row is retired. The leg
-- now rides the shared always-on door of the behaviour-kernel assembly, so the
-- "gate closed, directive never read" shape left with the key; the honest
-- degradation shape stays. ai.appauto.upgrade-advisor (the feature door) is
-- untouched. Old deployments converge via this replay; fresh installs get the
-- row removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.upgradeadvisor.upgrade-advisor-directives.enabled';
