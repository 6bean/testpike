-- R87-C debt retirement (config_switch ledger, retirement due 2026-12-31):
-- the goal-attribution governance row is retired. Both dialog legs (the
-- system-head clause group and the autonomous-carry attribution guard) now
-- ride the always-on posture: the published clause row and the built-in
-- conservative fallback stay, the off path (legacy carry without asking the
-- answer for an attribution frame) leaves with the key. Old deployments
-- converge via this replay; fresh installs get the row removed from the
-- regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.chat.goal-attribution.enabled';
