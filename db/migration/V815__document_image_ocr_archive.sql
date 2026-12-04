-- OCR text layer archived alongside the picture summary. The CPU engine
-- already reads every picture that passes through the summary leg; until now
-- its text was thrown away after the fallback decision, so reviewers could
-- not cross-check a summary against the characters actually drawn on the
-- picture, and the diff hint (picture text vs summary) had no reference.
-- Collection rides the same summary run and never blocks it: a failed or
-- empty read lands a status plus the named reason, the summary still books.
-- Status: 1 = archived text present, 2 = engine ran but produced no usable
-- text, 3 = engine read failed (reason in ocr_error).

ALTER TABLE tp_document_image
    ADD COLUMN IF NOT EXISTS ocr_text TEXT,
    ADD COLUMN IF NOT EXISTS ocr_engine VARCHAR(32),
    ADD COLUMN IF NOT EXISTS ocr_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS ocr_status SMALLINT,
    ADD COLUMN IF NOT EXISTS ocr_error VARCHAR(480);

COMMENT ON COLUMN tp_document_image.ocr_text IS
    'Plain OCR text layer of this picture, archived with the summary run (grid rows, top to bottom); NULL when collection is off or the engine produced nothing.';
COMMENT ON COLUMN tp_document_image.ocr_engine IS
    'Identifier of the OCR engine that produced ocr_text.';
COMMENT ON COLUMN tp_document_image.ocr_at IS
    'When the OCR text layer was archived.';
COMMENT ON COLUMN tp_document_image.ocr_status IS
    '1 = text archived, 2 = engine ran but produced no usable text, 3 = engine read failed (reason in ocr_error).';
COMMENT ON COLUMN tp_document_image.ocr_error IS
    'Named reason when ocr_status is 2 or 3; NULL when the text was archived.';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.image.ocr-archive', '1', '系统', 'int', 0,
     '原型图摘要时同步留档 OCR 文本层（默认 1 开启；关闭只停止新增留档，已有文本保留；采集失败不影响摘要）')
ON CONFLICT (config_key) DO NOTHING;
