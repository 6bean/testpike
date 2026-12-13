-- R87-A debt retirement (config_switch ledger): the evidence-anchor landing
-- gate is unconditional code behaviour now, so its switch row leaves the
-- config table. Old deployments converge via this replay; fresh installs get
-- the row removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.doc.anchor-required.enabled';
