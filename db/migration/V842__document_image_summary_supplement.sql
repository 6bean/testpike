-- Human supplement of one harvested prototype picture.
--
-- The vision model's summary card is deliberately structural (page name /
-- navigation / fields / actions / validation hints / verbatim numbered
-- annotations), and it is capped in length, so fine print, states and
-- non-numbered notes of a dense mockup are lost. A reviewer who sees the
-- original can add that missing evidence here; the column keeps the model
-- summary immutable (the re-parse upsert only refreshes transcript_summary)
-- so the record always shows what the model said and what the human added.
ALTER TABLE tp_document_image
    ADD COLUMN IF NOT EXISTS summary_supplement TEXT,
    ADD COLUMN IF NOT EXISTS supplement_by     BIGINT,
    ADD COLUMN IF NOT EXISTS supplement_at     TIMESTAMP;

COMMENT ON COLUMN tp_document_image.summary_supplement IS
    'Reviewer-written supplement merged into the digest injected into requirement extraction and case generation; NULL when the reviewer added nothing. The model summary stays untouched.';
COMMENT ON COLUMN tp_document_image.supplement_by IS
    'User id of the reviewer who last wrote the supplement (audit trail); NULL when no supplement exists.';
COMMENT ON COLUMN tp_document_image.supplement_at IS
    'Time the supplement was last written by a reviewer; cleared together with the supplement text.';
