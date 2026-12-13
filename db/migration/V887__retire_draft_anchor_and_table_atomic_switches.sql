-- R87-A debt retirement (config_switch ledger, retirement due 2026-12-08): the
-- server-side draft anchor and table-atomic markdown chunking are unconditional
-- code behaviour now, so their switch rows leave the config table. Old
-- deployments converge via this replay; fresh installs get the rows removed
-- from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.chat.draft-anchor-server-side.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.doc.table-atomic.enabled';
