-- Transcription booking columns for embedded-picture assets.
-- The asset table starts every harvest at transcribe_status='pending'; this
-- step adds the fields the shared single-image transcription channel writes
-- back once a run lands: the structured prototype summary card, the honest
-- failure reason, and which leg produced the result. Downstream text-image
-- matching reads transcript_summary only for rows at status 'done'.
ALTER TABLE tp_document_image
    ADD COLUMN IF NOT EXISTS transcript_summary TEXT,
    ADD COLUMN IF NOT EXISTS transcribe_error   VARCHAR(512),
    ADD COLUMN IF NOT EXISTS transcribe_route   VARCHAR(32);

COMMENT ON COLUMN tp_document_image.transcript_summary IS 'Structured prototype summary card (page name / navigation / field list / actions / validation hints) produced by the semantic transcription leg; NULL until the run books a result.';
COMMENT ON COLUMN tp_document_image.transcribe_error IS 'Honest failure reason for a rejected or failed transcription of this asset; cleared when a later run books a summary.';
COMMENT ON COLUMN tp_document_image.transcribe_route IS 'Winning leg recorded at write-back: vision-summary / ocr-derived; NULL for assets nothing has transcribed yet.';
