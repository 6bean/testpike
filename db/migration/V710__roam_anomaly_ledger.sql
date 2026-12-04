-- Migration: roam-testing agent foundation (run ledger + anomaly ledger).
-- One dispatched roam session owns exactly one running row in tp_roam_run;
-- anomalies detected during the walk persist to tp_roam_anomaly with a
-- per-session dedup hash so a re-emitted signal never doubles the pool.
-- The defect-draft and case-conversion steps of this batch consume these
-- rows; nothing here changes the whole-site survey tables.
-- Config seeds ride the same upgrade-replay + first-install channels as
-- every hot key; DO NOTHING keeps repeated replay idempotent and never
-- overwrites operator-adjusted values.

CREATE TABLE IF NOT EXISTS tp_roam_run (
    id                 BIGSERIAL PRIMARY KEY,
    project_id         BIGINT NOT NULL,
    explore_session_id BIGINT NOT NULL,
    target_text        TEXT NOT NULL,
    start_url          TEXT NOT NULL,
    status             VARCHAR(16) NOT NULL DEFAULT 'running',
    rules_snapshot     JSONB NOT NULL DEFAULT '{}'::jsonb,
    started_at         TIMESTAMP NOT NULL DEFAULT now(),
    finished_at        TIMESTAMP,
    CONSTRAINT ck_roam_run_status CHECK (status IN ('running', 'done', 'stopped'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_roam_run_session
    ON tp_roam_run (explore_session_id);
CREATE INDEX IF NOT EXISTS ix_roam_run_project
    ON tp_roam_run (project_id, status);

CREATE TABLE IF NOT EXISTS tp_roam_anomaly (
    id                 BIGSERIAL PRIMARY KEY,
    roam_run_id        BIGINT NOT NULL REFERENCES tp_roam_run (id) ON DELETE CASCADE,
    project_id         BIGINT NOT NULL,
    explore_session_id BIGINT NOT NULL,
    anomaly_kind       VARCHAR(32) NOT NULL,
    page_url           TEXT NOT NULL,
    dedup_hash         VARCHAR(64) NOT NULL,
    evidence           JSONB NOT NULL DEFAULT '{}'::jsonb,
    status             VARCHAR(16) NOT NULL DEFAULT 'open',
    created_at         TIMESTAMP NOT NULL DEFAULT now(),
    updated_at         TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT ck_roam_anomaly_kind CHECK (anomaly_kind IN
        ('console', 'network', 'layout', 'dead-link', 'not-in-ledger')),
    CONSTRAINT ck_roam_anomaly_status CHECK (status IN
        ('open', 'drafted', 'dismissed')),
    CONSTRAINT uk_roam_anomaly_dedup UNIQUE (explore_session_id, dedup_hash)
);
CREATE INDEX IF NOT EXISTS ix_roam_anomaly_run
    ON tp_roam_anomaly (roam_run_id, status);

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('explore.roam.allow-prod', '0', '系统', 'bool', 0, '允许对生产域名发起探索测试（默认关闭；关闭时生产名单内的起始地址会被拒绝，开启后可立即重新发起，无需重启）'),
('explore.roam.max-pages', '20', '系统', 'int', 0, '单次探索任务最多访问的页面数（有效范围 1~200，默认 20；达到上限后本次漫游正常收尾并保留已入账异常，修改后立即生效）'),
('explore.roam.deadline-seconds', '1800', '系统', 'int', 0, '单次探索任务的墙钟时限（秒，有效范围 60~7200，默认 1800；到时自动停止，已入账异常不受影响，修改后立即生效）')
ON CONFLICT (config_key) DO NOTHING;

COMMENT ON TABLE tp_roam_run IS 'Roam-testing run ledger: one row per dispatched roam session with frozen walk rules';
COMMENT ON TABLE tp_roam_anomaly IS 'Roam anomaly ledger: persisted anomalies from the five roam detection channels';
