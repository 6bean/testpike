-- Image-document async transcription, state-machine foundation: image uploads
-- land at status 0 (parsing) carrying a fresh generation token instead of
-- being parsed inside the request. The internal parse-result door may mutate
-- the row only while it is still at status 0 with the same token, so a
-- superseded generation or a duplicate write-back can never overwrite a
-- finished row. Keys are the factory defaults of the ai.doc.image.* family
-- (deadline 1800 pairs with the consumer ack window >= 2x and the vhost
-- consumer_timeout review carried by the consumer segment; do not split them).
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

ALTER TABLE tp_document ADD COLUMN IF NOT EXISTS parse_token VARCHAR(64);

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.image.max-mb', '10', '系统', 'int', 0,
     '单张图片上传大小上限（MB，默认 10；超限会提示实际大小与上限，可在此调整更大值后重新上传）'),
    ('ai.doc.image.min-side-px', '500', '系统', 'int', 0,
     '图片可转录的短边最低像素（默认 500；低于此值无法转录，会提示改传原始截图后重新上传）'),
    ('ai.doc.image.downscale-max-px', '4096', '系统', 'int', 0,
     '图片送模型前的最长边像素（默认 4096；超限自动缩放副本送模，原文件不受影响）'),
    ('ai.doc.image.transcribe-max-chars', '20000', '系统', 'int', 0,
     '单张图片转录字符上限（默认 20000；超长截断并在转录稿中显式标注，不静默丢弃）'),
    ('ai.doc.image.parse-deadline-seconds', '1800', '系统', 'int', 0,
     '单张图片转录总时限（秒，默认 1800；超时行置为失败态，可在「需求提取」列表重新提交）'),
    ('ai.doc.image.llm-timeout-seconds', '', '系统', 'string', 0,
     '图片转录单次模型调用超时（秒；留空沿用全局大模型超时，填写时不得低于 800）')
ON CONFLICT (config_key) DO NOTHING;
