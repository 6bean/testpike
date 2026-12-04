-- Migration V760: judge records keep the evidence table produced by the
-- decomposed verdict template, so a reviewer can replay why each dimension
-- scored or was voided. Nullable on purpose: records written by the direct
-- template carry no rows and read back as an empty list.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

ALTER TABLE tp_judge_record ADD COLUMN IF NOT EXISTS evidence_table jsonb;

COMMENT ON COLUMN tp_judge_record.evidence_table IS 'Evidence rows of a decomposed verdict: dimension, atomic sub-question, answer, verbatim anchor and grounded flag; empty for direct-template records';
