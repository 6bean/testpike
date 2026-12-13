-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the three mock-drafting governance rows (directive templates for the
-- draft-generation and miss-time fallback legs, plus the exhaustive-recall
-- clause switch) are retired. Both faces now ride the shared always-on doors
-- in the behaviour-kernel assembly and the recall switch piece; the honest
-- degradation shapes stay (missing published row, failing read). Old
-- deployments converge via this replay; fresh installs get the rows removed
-- from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.mock.draft-gen-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.mock.llm-fallback-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.mock.recall-directive.enabled';
