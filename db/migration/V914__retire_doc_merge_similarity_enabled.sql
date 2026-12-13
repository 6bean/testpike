-- R87-C debt retirement (config_switch ledger, retirement due 2026-12-31):
-- the merge-similarity park switch is retired. Requirement-point near-duplicate
-- clustering now rides the semantic face unconditionally: an off row only
-- restores the verbatim-title grouping, which lets the same rule restated under
-- another wording survive as two separate points — the exact miss the semantic
-- face exists to catch. The similarity threshold stays the operator-facing
-- control. Old deployments converge via this replay; fresh installs get the
-- row removed from the regenerated schema init.
DELETE FROM tp_sys_config WHERE config_key='ai.doc.merge-similarity.enabled';
