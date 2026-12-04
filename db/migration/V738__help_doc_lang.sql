-- Help-doc internationalization: add a language dimension to tp_help_doc so each
-- functional domain keeps independent zh/en chapters (design ruling / R82).
-- Existing rows belong to the Chinese corpus and are backfilled to 'zh'; chapter
-- body values are business content data, not code text.
-- Replay-safe by construction: every statement below is idempotent, so running
-- this version twice on the same database changes nothing the second time.
ALTER TABLE tp_help_doc ADD COLUMN IF NOT EXISTS lang VARCHAR(8) NOT NULL DEFAULT 'zh';
UPDATE tp_help_doc SET lang = 'zh' WHERE lang IS NULL OR btrim(lang) = '';
ALTER TABLE tp_help_doc DROP CONSTRAINT IF EXISTS uq_help_doc_domain_sort;
ALTER TABLE tp_help_doc DROP CONSTRAINT IF EXISTS uq_help_doc_domain_sort_lang;
ALTER TABLE tp_help_doc ADD CONSTRAINT uq_help_doc_domain_sort_lang UNIQUE (domain_code, sort_no, lang);
COMMENT ON COLUMN tp_help_doc.lang IS 'Chapter language code (lowercase primary language tag such as zh/en; the AI completion channel writes translated rows under the same domain_code and sort_no)';
