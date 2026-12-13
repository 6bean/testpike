-- R87-C debt retirement (config_switch ledger, retirement due 2026-12-31):
-- the honest-refusal regression park switch is retired. The regression round
-- now rides the always-on posture: an off row only removes the regression
-- that catches a confident answer with no grounding, which is the exact
-- failure the round exists to run. The cadence key (interval-minutes, 0
-- parks the cadence) and the round budget stay the operator-facing controls.
-- Old deployments converge via this replay; fresh installs get the row
-- removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.chat.honest-regression.enabled';
