-- Cross-document same-key fold accounting on the fidelity face itself.
-- Joint set extraction merges requirement items that carry the same
-- normalised title across member documents; the merge book (before/after
-- roster counts plus the merged title pairs with their contributing
-- documents) lands as one JSONB column on tp_doc_extract_fidelity instead
-- of a second ledger table. Doors that fold nothing (single-document runs,
-- spec and qa planes) keep the column null, so the legacy replay equality
-- stays byte-identical for them.
ALTER TABLE tp_doc_extract_fidelity
    ADD COLUMN IF NOT EXISTS fold_ledger JSONB;

COMMENT ON COLUMN tp_doc_extract_fidelity.fold_ledger IS
    'Cross-document same-key fold account of this generation: before/after item counts and the merged title roster with contributing document ids. Null on every plane that folds nothing.';
