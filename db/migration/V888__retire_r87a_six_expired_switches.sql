-- R87-A debt retirement (config_switch ledger, retirement due 2026-12-08): measured
-- confidence, semantic coverage reconciliation, prototype conformance material,
-- style few-shot injection, context self-heal and goal echo are unconditional
-- code behaviour now, so their switch rows leave the config table. Old
-- deployments converge via this replay; fresh installs get the rows removed
-- from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.gen.confidence-signals.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.gen.coverage-semantic.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.gen.prototype-conformance.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.kb.style-fewshot.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.ctx.over-budget-heal.enabled';
DELETE FROM tp_sys_config WHERE config_key='ai.chat.goal-echo.enabled';
