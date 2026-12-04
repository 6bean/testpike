-- Lineage column for variant-expanded evaluation samples: every row produced
-- by a variant batch carries its generation batch id, so one whole batch can
-- be removed exactly on rollback without touching hand-authored rows and
-- without any set-wide delete-and-rebuild.
ALTER TABLE tp_judge_sample ADD COLUMN IF NOT EXISTS gen_batch VARCHAR(80);
CREATE INDEX IF NOT EXISTS idx_judge_sample_gen_batch
    ON tp_judge_sample (gen_batch) WHERE gen_batch IS NOT NULL;
COMMENT ON COLUMN tp_judge_sample.gen_batch IS 'Identifier of the generation batch that produced this sample row; null for hand-authored or imported rows. Rollback removes exactly the rows carrying one batch id';
