-- Vision re-run material archive: stores the exact bytes a vision face sent to
-- the model, so a face can be re-run later without the caller still holding the
-- picture. Rows are written at the moment the model is called and are bounded
-- three ways (single payload budget, rows per target, retention days) because
-- pictures are large: a payload over the budget is kept as a marker row with
-- its digest and byte count instead of the bytes, so a re-run answers why it
-- cannot proceed instead of offering a broken path.

CREATE TABLE IF NOT EXISTS tp_vision_material (
    id BIGSERIAL PRIMARY KEY,
    feature VARCHAR(48) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id VARCHAR(128) NOT NULL,
    mime VARCHAR(64) NOT NULL,
    digest VARCHAR(64) NOT NULL,
    payload_bytes INTEGER NOT NULL,
    stored_bytes INTEGER,
    truncated BOOLEAN NOT NULL DEFAULT FALSE,
    content_gzip BYTEA,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_vision_material_target
    ON tp_vision_material (feature, target_type, target_id, id DESC);

CREATE INDEX IF NOT EXISTS idx_vision_material_expires
    ON tp_vision_material (expires_at);

COMMENT ON TABLE tp_vision_material IS 'Vision re-run material archive: one row per archived input payload';
COMMENT ON COLUMN tp_vision_material.target_type IS 'Business object kind the vision run targeted';
COMMENT ON COLUMN tp_vision_material.digest IS 'Digest of the payload the model saw, same source as the run ledger';
COMMENT ON COLUMN tp_vision_material.truncated IS 'True when the payload exceeded the size budget and only the marker row was kept';
COMMENT ON COLUMN tp_vision_material.content_gzip IS 'Gzip-compressed payload bytes; null for a truncated marker row';
COMMENT ON COLUMN tp_vision_material.expires_at IS 'Retention deadline; the sweep deletes the row and its bytes';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('vision.material.max-bytes', '8388608', '系统', 'int', 0,
     '单个视觉素材归档的字节上限（默认 8388608，即 8MB）：超过上限只记摘要与字节数的标记行，不存图片本体，重跑时会说明素材过大；调大即生效'),
    ('vision.material.max-per-target', '20', '系统', 'int', 0,
     '同一目标同一功能保留的素材行数上限（默认 20）：超出时删除最旧的行，控制单目标占用；调大即生效'),
    ('retention.vision-material-days', '30', '系统', 'int', 0,
     '视觉素材归档的保留天数（默认 30）：到期删除素材字节；台账行与图片本身不受影响，需要更长时间的回看重跑可调大')
ON CONFLICT (config_key) DO NOTHING;
