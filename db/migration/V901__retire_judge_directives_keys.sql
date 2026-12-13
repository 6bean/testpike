-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the two judge-plane governance rows (qa-generation behaviour-directive
-- template switch and exhaustive-recall clause switch) are retired. Both
-- faces now ride the shared always-on doors of the behaviour-kernel assembly
-- and the recall switch; the honest-degradation shapes (missing published
-- row, failing read) stay. Old deployments converge via this replay; fresh
-- installs get the rows removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.judge.qa-gen-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.judge.recall-directive.enabled';
