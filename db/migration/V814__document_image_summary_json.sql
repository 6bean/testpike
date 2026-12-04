-- Structured vision output of the prototype summary card (YU batch,).
-- The free markdown card stays in transcript_summary for rendering and
-- comparison; this column keeps the validated structure (schema id plus one
-- named section per card part) so downstream injection and diff comparison
-- read named sections instead of re-parsing prose. NULL means the answer
-- degraded to format=text-fallback and no structure was invented.
ALTER TABLE tp_document_image
    ADD COLUMN IF NOT EXISTS summary_json JSONB;

COMMENT ON COLUMN tp_document_image.summary_json IS 'Validated structured summary of this image (schema id plus named sections); NULL when the run degraded to verbatim text and no structure was claimed.';
