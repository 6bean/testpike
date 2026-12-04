-- Retention window for the archived OCR text layer of document pictures.
-- The text layer can reach tens of thousands of characters per picture and is
-- fully reproducible by re-parsing the picture, so it must not accumulate
-- forever (bounded-growth ruling). Expiry clears only the text layer and its
-- metadata; the picture row, its transcript summary and its matches stay.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('retention.doc-image-ocr-days', '90', '系统', 'int', 0,
     '原型图 OCR 留档文本的保留天数（默认 90）：到期后清空留档文本与引擎标记、保留图片摘要，重新解析图片会在摘要同批重新留档；调大保留更久，保存即生效')
ON CONFLICT (config_key) DO NOTHING;
