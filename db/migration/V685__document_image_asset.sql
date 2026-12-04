-- Embedded picture assets harvested from office documents at parse time.
-- Before this table, pictures inside a .docx only left a placeholder line in
-- the extracted text, so prototype screenshots shipped inside a Word spec
-- were lost to the AI chain entirely. One row per (document, unique picture
-- bytes): the sha256 is computed by the scanner, deduped per document, and
-- the raw bytes go to object storage under storage_key so the existing
-- single-image transcription channel can consume them unchanged (one channel,
-- never a second one). page_no / para_index / anchor_heading record where the
-- picture sat in the body flow so the later text-image matching can prefer
-- structurally anchored candidates over pure semantic guesses.
CREATE TABLE IF NOT EXISTS tp_document_image (
    id             BIGSERIAL PRIMARY KEY,
    document_id    BIGINT       NOT NULL REFERENCES tp_document (id) ON DELETE CASCADE,
    file_name      VARCHAR(255) NOT NULL,
    media_type     VARCHAR(32)  NOT NULL,
    sha256         CHAR(64)     NOT NULL,
    byte_size      BIGINT       NOT NULL,
    page_no        INTEGER,
    para_index     INTEGER,
    anchor_heading VARCHAR(255),
    storage_key    VARCHAR(512),
    transcribe_status VARCHAR(32) NOT NULL DEFAULT 'pending',
    created_at     TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at     TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT tp_document_image_doc_sha_unique UNIQUE (document_id, sha256)
);

CREATE INDEX IF NOT EXISTS idx_tp_document_image_document
    ON tp_document_image (document_id);

COMMENT ON TABLE tp_document_image IS 'Unique embedded pictures harvested from a document at parse time, with body-flow anchors and object-storage keys (asset sub-table, one row per document plus picture hash).';
COMMENT ON COLUMN tp_document_image.sha256 IS 'Lowercase hex digest of the picture bytes; the per-document dedupe key (UNIQUE with document_id).';
COMMENT ON COLUMN tp_document_image.page_no IS 'Best-effort page number counted from explicit page breaks before the anchor; NULL when the file carries no break marks.';
COMMENT ON COLUMN tp_document_image.storage_key IS 'Object-storage key of the raw picture bytes, reused verbatim by the single-image transcription channel.';
COMMENT ON COLUMN tp_document_image.transcribe_status IS 'pending / running / done / failed mirror of the shared transcription channel outcome for this asset.';
