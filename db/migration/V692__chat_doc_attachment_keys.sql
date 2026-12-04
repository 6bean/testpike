-- Factory keys for the chat document-attachment channel .
-- Attaching a text-format document to a dialog question folds its extracted
-- text into the question as an isolated <doc_upload> context card. These two
-- keys decide the master switch and the inline character bound; both are
-- hot-reload: editing the value on the system-config page takes effect on
-- the next send, no restart.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.chat.doc-attachment.enabled', 'true', '系统', 'bool', 0,
     '对话文档附件开关（默认开：在「AI 对话」输入区附加 md/txt/csv/pdf/docx/xlsx/pptx 文件，正文在长度上限内直接并入本条问题的上下文；关闭后附加文档会被拒绝并提示本配置项；保存即生效，无需重启）'),
    ('ai.chat.doc-attachment.inline-max-chars', '8000', '系统', 'int', 0,
     '对话文档附件并入上下文的正文字符上限（默认 8000，允许 1~200000：超限的文档会提示改到「需求提取」页注册为文档走全链提取；调大则更多长文可直接随问发送；保存即生效，无需重启）')
ON CONFLICT (config_key) DO NOTHING;
