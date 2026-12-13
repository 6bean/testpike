-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the visual-locate behaviour-directive governance row is retired. The leg
-- now rides the shared always-on door of the behaviour-kernel assembly, so
-- the "gate closed, template never read" shape left with the key; the
-- honest-degradation shape stays. ai.vision.enabled and
-- ai.vision.appauto-locate (the feature doors) are untouched. Old
-- deployments converge via this replay; fresh installs get the row removed
-- from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.vision.locate-directives.enabled';
