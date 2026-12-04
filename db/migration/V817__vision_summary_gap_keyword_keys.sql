-- Keys for the deterministic gap keywords between a picture's OCR text layer
-- and the model summary shown in the comparison window: the reviewer sees the
-- words the picture carries but the summary never wrote.
--   ai.doc.image.summary.missing-max      upper bound of the keyword list (noise guard)
--   ai.doc.image.summary.missing-min-len  shortest character run counted as a keyword
-- Both are hot-reloaded; the comparison window reads them on every request.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.image.summary.missing-max', '40', '系统', 'int', 0,
     '摘要缺漏关键词清单的最大条数（默认 40）：图片文字很多时只列最前面的若干个，调小清单更短，保存即生效'),
    ('ai.doc.image.summary.missing-min-len', '2', '系统', 'int', 0,
     '摘要缺漏关键词的最短长度（默认 2 个字符）：短于此的片段不列为关键词，调大清单更少，保存即生效')
ON CONFLICT (config_key) DO NOTHING;
