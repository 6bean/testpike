-- Generation token of the embedded-picture transcription channel.
-- Until this column the asset write-back could only be pinned by "the row is
-- not done yet", so a single-picture rerun had no way to stop a slow older
-- run from landing on top of the fresh one. The token is stamped when the
-- channel dispatches a run and the write-back door accepts only the run that
-- still owns the row — the same grammar as the document branch, one spelling
-- for both legs of the queue.
ALTER TABLE tp_document_image
    ADD COLUMN IF NOT EXISTS transcribe_token VARCHAR(64);

COMMENT ON COLUMN tp_document_image.transcribe_token IS 'Generation token of the run that most recently took this asset row over (set by a single-picture rerun). The write-back door accepts a receipt only while the row carries no token or carries the receipt token, so an older run answering after a rerun can never overwrite the fresh summary; NULL means the row has not been rerun and its first run stays guarded by the status field alone.';
