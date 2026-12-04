-- Extend the command-type domain with the whole-platform upgrade pipeline
-- command, consumed by the installkit service-agent over the enroll-token
-- heartbeat channel. It carries no single artifact: the agent runs the
-- unified upgrade recipe (fetch / baseline / migrate / images / rollout /
-- probe) pinned to target_version, so the enqueue gate demands a version
-- pin and an enroll-token target only. Mirrors
-- ClusterCommandServiceImpl.COMMAND_TYPES and docs/18 IT-W6-55 — same set,
-- wider CHECK; no structural change. Repeated enqueues while one upgrade is
-- still live join the existing command row (in-flight guard), so a double
-- click never queues a second run.
-- Regenerate the install screen artifact with tools/ops/gen_schema_init.sh;
-- apply to a chain slot with tools/ops/apply_slot_migration.sh (Flyway is not
-- enabled here — slot replay is the single manual channel).

ALTER TABLE tp_cluster_command DROP CONSTRAINT IF EXISTS ck_cluster_command_type;
ALTER TABLE tp_cluster_command
    ADD CONSTRAINT ck_cluster_command_type CHECK
    (command_type IN ('engine-install', 'engine-uninstall', 'engine-upgrade',
                      'engine-rollback', 'scale-in', 'node-remove',
                      'platform-service-upgrade', 'platform-service-rollback',
                      'agent-upgrade', 'agent-rollback',
                      'platform-service-control', 'node-self-check',
                      'platform-upgrade'));
COMMENT ON COLUMN tp_cluster_command.command_type IS
    'Command-type domain (CHECK thirteen members; extending the set requires syncing the contract line in docs/18)';
