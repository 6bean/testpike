-- Batch watchdog clock re-anchor: the total-timeout clock measures execution
-- time, not queue time. The batch row carries an explicit anchor that start,
-- resume, crash recovery and the first dispatch each rewrite to now(); the
-- watchdog compares that anchor, falling back to the creation stamp for rows
-- written before this column existed. Without it a batch paused for hours
-- resumed straight into a timeout, and a batch that queued behind other
-- batches spent its whole budget waiting instead of running.
--
-- Flyway is not wired in this project: apply manually to the target database
-- (DBA path in production), then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.

ALTER TABLE tp_exec_batch ADD COLUMN IF NOT EXISTS watchdog_anchor_at TIMESTAMPTZ;
COMMENT ON COLUMN tp_exec_batch.watchdog_anchor_at IS 'Total-timeout clock anchor rewritten by start / resume / crash recovery / first dispatch; queued and paused time do not count (NULL falls back to started_at)';
UPDATE tp_exec_batch SET watchdog_anchor_at = started_at WHERE watchdog_anchor_at IS NULL;
