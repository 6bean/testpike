-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the four appauto behaviour-directive legs (matrix sampling, natural-language
-- step drafting, popup-rule learning, record reverse) now ride the published
-- template unconditionally through the always-on door in the shared
-- behaviour-kernel assembly piece; the honest degradation shapes stay (missing
-- published row, failing read). Old deployments converge via this replay;
-- fresh installs get the rows removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.appauto.matrix-sample-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.appauto.nl-step-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.appauto.popup-learn-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.appauto.record-to-flow-directives.enabled';
