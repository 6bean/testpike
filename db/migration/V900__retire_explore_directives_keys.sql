-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the two autonomous-exploration governance rows (web and mobile
-- behaviour-directive template switches) are retired. Both exploration
-- modalities now ride the published family row through the shared always-on
-- door of the behaviour-kernel assembly; the honest-degradation shapes
-- (missing published row, failing read) stay. Old deployments converge via
-- this replay; fresh installs get the rows removed from the regenerated
-- schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.explore.web-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.explore.mobile-directives.enabled';
