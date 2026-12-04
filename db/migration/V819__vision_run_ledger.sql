-- Vision analysis ledger: one row per vision-face run (prototype summary,
-- verbatim transcript, failure screenshot, user image, visual locate, popup
-- learning, failure attribution). Per-feature re-run, diff comparison and
-- prompt-version traceability all read this account instead of re-deriving
-- state from the picture rows. Rows are bounded by the retention key seeded
-- below, because every row carries a rendered output and they accumulate on
-- every re-run.

CREATE TABLE IF NOT EXISTS tp_vision_run (
    id BIGSERIAL PRIMARY KEY,
    feature VARCHAR(48) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id VARCHAR(128) NOT NULL,
    input_digest VARCHAR(64),
    prompt_version VARCHAR(64),
    model VARCHAR(128),
    status VARCHAR(16) NOT NULL DEFAULT 'running',
    output_json JSONB,
    error_key VARCHAR(96),
    error_text TEXT,
    prompt_tokens INTEGER,
    completion_tokens INTEGER,
    duration_ms INTEGER,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ,
    CONSTRAINT tp_vision_run_status_check CHECK (status IN ('running', 'succeeded', 'failed', 'refused'))
);

CREATE INDEX IF NOT EXISTS idx_vision_run_feature_digest
    ON tp_vision_run (feature, input_digest);

CREATE INDEX IF NOT EXISTS idx_vision_run_target
    ON tp_vision_run (target_type, target_id);

CREATE INDEX IF NOT EXISTS idx_vision_run_created_at
    ON tp_vision_run (created_at);

COMMENT ON TABLE tp_vision_run IS 'Vision analysis ledger: one row per vision-face run';
COMMENT ON COLUMN tp_vision_run.feature IS 'Vision face token matching the output schema feature token';
COMMENT ON COLUMN tp_vision_run.input_digest IS 'Digest of the input material so an unchanged input can reuse the previous answer';
COMMENT ON COLUMN tp_vision_run.status IS 'running, succeeded, failed or refused';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('retention.vision-run-days', '90', '系统', 'int', 0,
     '视觉分析台账的保留天数（默认 90）：到期删除台账行并连带其输出文本，图片与文档本身不受影响；需要更长的改版比对可调大，保存即生效')
ON CONFLICT (config_key) DO NOTHING;
