-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the two requirement-extraction governance rows (behaviour-directive
-- template switch and exhaustive-recall clause switch) are retired. The face
-- now rides the shared always-on doors in the behaviour-kernel assembly and
-- the recall switch piece; honest degradation shapes (missing published row,
-- failing read) stay. Old deployments converge via this replay; fresh
-- installs get the rows removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.doc.extract-directives.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.doc.recall-directive.enabled';
