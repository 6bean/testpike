-- R87-B debt retirement (config_switch ledger): the dialog behaviour
-- directives now ride every turn unconditionally (the published
-- chat-behavior-directives template row is the single head source, the
-- conservative built-in stays the fallback), so the hot-update switch row
-- leaves the config table. Old deployments converge via this replay; fresh
-- installs get the row removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.chat.behavior-directives.enabled';
