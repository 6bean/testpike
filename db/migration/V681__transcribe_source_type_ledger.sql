-- Transcription provenance columns for the image-document chain.
-- tp_doc_extract_fidelity gains source_type, the honesty face of which material an
-- extraction generation actually read (a transcribed image is never booked as if a
-- human-typed source were read natively). tp_document gains transcribe_route, which
-- leg of the two-level transcriber produced the chunks currently stored for the row.
-- The value sets are pinned by CHECK: a mislabeled write fails loudly at the door
-- instead of silently faking a native-text run.
ALTER TABLE tp_doc_extract_fidelity
    ADD COLUMN IF NOT EXISTS source_type VARCHAR(20) NOT NULL DEFAULT 'native-text'
    CHECK (source_type IN ('native-text', 'vision-transcribe', 'ocr-transcribe', 'raster-pdf'));

COMMENT ON COLUMN tp_doc_extract_fidelity.source_type IS 'Material provenance of the extraction generation: native-text = source read as uploaded; vision-transcribe / ocr-transcribe = machine transcription of an image document; raster-pdf = page rasterization of a text-less PDF';

ALTER TABLE tp_document
    ADD COLUMN IF NOT EXISTS transcribe_route VARCHAR(20) NULL
    CHECK (transcribe_route IS NULL OR transcribe_route IN ('vision-transcribe', 'ocr-transcribe', 'raster-pdf'));

COMMENT ON COLUMN tp_document.transcribe_route IS 'Transcriber leg that produced the chunks of the current parse generation (set by the internal parse-result door, cleared when a reparse rotates the generation); NULL = not a machine-transcribed row';
