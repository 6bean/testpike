-- R87-A debt retirement (config_switch ledger): the duplicate-detection gate
-- and the same-call replay guard are unconditional code behaviour now, so
-- their switch rows leave the config table. Old deployments converge via
-- this replay; fresh installs get the rows removed from the regenerated
-- schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.dedup.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.tool.fc-dedup.enabled';
