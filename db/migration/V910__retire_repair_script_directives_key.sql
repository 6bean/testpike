-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the script-repair behaviour-directive governance row is retired. Both
-- repair legs (the B4 auto-repair loop and the dialog repair-draft head)
-- share this key and template family, and now ride the shared always-on
-- door of the behaviour-kernel assembly, so the "gate closed, template
-- never read" shape left with the key; the honest-degradation shape
-- stays. ai.repair.enabled (the feature door) is untouched. Old
-- deployments converge via this replay; fresh installs get the row removed
-- from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.repair.script-repair-directives.enabled';
