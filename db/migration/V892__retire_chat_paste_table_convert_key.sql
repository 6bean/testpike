-- R87-A debt retirement (config_switch ledger): pasted clipboard tables now
-- always convert to GitHub-flavored Markdown at the composer caret, so the
-- hot-update switch row leaves the config table. Old deployments converge via
-- this replay; fresh installs get the row removed from the regenerated schema
-- init.
DELETE FROM tp_sys_config WHERE config_key='ai.chat.paste-table-convert.enabled';
