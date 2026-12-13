-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the three dialog behaviour-directive legs (rolling compression, user-image
-- read, failure-scene read) now ride the published template unconditionally
-- through the always-on door in the shared behaviour-kernel assembly piece;
-- the honest degradation shapes stay (missing published row, failing read).
-- Old deployments converge via this replay; fresh installs get the rows
-- removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.aichat.dialog-summary-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.aichat.user-image-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.aichat.failure-scene-directives.enabled';
