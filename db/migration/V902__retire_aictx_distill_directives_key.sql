-- R87-B debt retirement (config_switch ledger, retirement due 2026-12-15):
-- the aictx correction-distillation governance row is retired. The distill
-- leg now rides the shared always-on door of the behaviour-kernel assembly;
-- the honest-degradation shapes (missing published row, failing read) stay.
-- Old deployments converge via this replay; fresh installs get the row
-- removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.aictx.ctx-distill-directives.enabled';
