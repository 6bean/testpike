-- Image-parsing stall window (zombie guard for the async transcription
-- chain). An image upload rides tp_document.status=0 until the async
-- transcription writes back; if the
-- consumer dies the row would stay "parsing" forever. The stall sweeper's
-- image branch reclaims rows idle past this window back to the failed
-- state, where the list offers a re-parse (fresh generation token). The
-- window must stay above ai.doc.image.parse-deadline-seconds (1800s = 30
-- min) plus a write-back margin; factory 45 keeps a still-healthy run
-- untouched. Flyway is not wired in this project: apply manually to the
-- target database, then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.image.parse-stall-minutes', '45', '系统', 'int', 0,
     '图片解析停滞判定窗口（分钟，默认 45，需大于转录时限 30 分钟；超过该时长未回写的解析中行会置为失败，可在「需求提取」列表点「重新解析」重试）')
ON CONFLICT (config_key) DO NOTHING;
