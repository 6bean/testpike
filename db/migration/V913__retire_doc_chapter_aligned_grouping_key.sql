-- R87-C debt retirement (config_switch ledger, retirement due 2026-12-31):
-- the chapter-aligned grouping park switch is retired. Extraction grouping
-- now rides the chapter-boundary face unconditionally: an off row only
-- restores the budget-only weld that seals unrelated chapters into one
-- context node, which is the exact failure the aligned face exists to
-- prevent. The node caps and the chapter-span cap stay the operator-facing
-- controls. Old deployments converge via this replay; fresh installs get the
-- row removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.doc.chapter-aligned-grouping.enabled';
