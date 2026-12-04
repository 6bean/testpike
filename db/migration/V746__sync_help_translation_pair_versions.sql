-- Align every translated help row with its authoritative Chinese source pair.
-- The language-completion track stamped the global help.doc-version onto derived
-- rows instead of the version of the Chinese chapter it translated, so the
-- bilingual pair ledger desynchronised (pair-version-desync breaches in the
-- help sync gate). Copy the source-pair version per row; the sync gate treats a
-- versioned pair as one bilingual unit, matching the R82 same-batch rule that a
-- chapter update refreshes both tracks together.
-- Idempotent: replaying after alignment writes zero rows.
UPDATE tp_help_doc e
SET version = z.version
FROM tp_help_doc z
WHERE z.domain_code = e.domain_code
  AND z.sort_no = e.sort_no
  AND z.lang = 'zh'
  AND e.lang <> 'zh'
  AND e.version IS DISTINCT FROM z.version;
