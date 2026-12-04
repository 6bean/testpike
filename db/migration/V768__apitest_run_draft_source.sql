-- Migration V768: draft runs record whether the dispatched envelope came from the
-- saved request definition or from the editor's unsaved draft, and keep the draft
-- payload the envelope was assembled from (history replay, defect forensics and the
-- "preview equals what was sent" acceptance both read the same frozen snapshot).
-- Idempotent: column additions are guarded; the default keeps every existing row a
-- saved run, so replaying the migration on an upgraded database is a no-op.
-- Flyway is not wired in this project: apply manually to the target database, then
-- regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

ALTER TABLE tp_apitest_run
    ADD COLUMN IF NOT EXISTS source varchar(16) NOT NULL DEFAULT 'saved';

ALTER TABLE tp_apitest_run
    ADD COLUMN IF NOT EXISTS draft_snapshot jsonb;

COMMENT ON COLUMN tp_apitest_run.source IS
    'saved = envelope assembled from tp_apitest_request; draft = assembled from draft_snapshot (unsaved editor state)';

COMMENT ON COLUMN tp_apitest_run.draft_snapshot IS
    'Frozen editor draft payload for a draft run (method/urlPath/headers/body/auth/assertions); null for saved runs';
