-- AI completion channel bookkeeping columns for tp_help_doc (design ruling R82).
-- translation_source records who authored a chapter row; review_status carries the
-- pending-review flag for AI whole-chapter generations triggered when a domain has
-- no help content in any language.
-- Replay-safe by construction: every statement below is idempotent, so running
-- this version twice on the same database changes nothing the second time.
ALTER TABLE tp_help_doc ADD COLUMN IF NOT EXISTS translation_source VARCHAR(16) NOT NULL DEFAULT 'human';
ALTER TABLE tp_help_doc ADD COLUMN IF NOT EXISTS review_status VARCHAR(16);
UPDATE tp_help_doc SET translation_source = 'human' WHERE translation_source IS NULL OR btrim(translation_source) = '';
COMMENT ON COLUMN tp_help_doc.translation_source IS 'Authoring origin of the chapter row: human for authored/seeded corpus, ai for rows written by the AI completion channel';
COMMENT ON COLUMN tp_help_doc.review_status IS 'NULL when no review is required; pending_review marks AI whole-chapter generations awaiting management-side review';
