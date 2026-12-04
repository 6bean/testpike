-- Landing misses after a platform swap: the wave receipt said the new package
-- was installed, but the host keeps reporting the old version as running. The
-- ledger row of node x family carries the attempt streak, the version the
-- streak refers to, the attempt landing already counted (de-duplication so one
-- attempt counts once no matter how often the host reports) and the pending
-- confirmation stamp surfaced on the component row.
ALTER TABLE tp_cluster_component
    ADD COLUMN IF NOT EXISTS startup_failure_streak    INT          NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS startup_failure_version   VARCHAR(80),
    ADD COLUMN IF NOT EXISTS startup_failure_seen_at   TIMESTAMP,
    ADD COLUMN IF NOT EXISTS pending_confirmation_at   TIMESTAMP;

COMMENT ON COLUMN tp_cluster_component.startup_failure_streak IS 'Consecutive swap attempts after which the node still reported the old version as running (reset to 0 as soon as the target version is observed)';
COMMENT ON COLUMN tp_cluster_component.startup_failure_version IS 'Target version the streak refers to; a different target starts a fresh streak';
COMMENT ON COLUMN tp_cluster_component.startup_failure_seen_at IS 'Landing time of the attempt already counted, so one attempt never counts twice';
COMMENT ON COLUMN tp_cluster_component.pending_confirmation_at IS 'Stamp when the streak reached the configured threshold: the new version is parked as pending confirmation and the plan brakes instead of retrying automatically';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
VALUES
    ('cluster.upgrade.startup-failure-threshold', '3', 'APP自动化', 'int', 0,
     '换装后启动失败判定阈值（默认 3；同一新版连续 3 次换装后主机仍报旧版本在跑，就把该新版标为待确认并停止自动重试，改动后立即生效）')
ON CONFLICT (config_key) DO NOTHING;
