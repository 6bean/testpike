-- Migration: intent-selection axis on the golden drift verdict ledger.
-- The golden replay gate covered the prompt axes (template / route / head) and
-- the document pipeline. This widens the SAME ledger to the intent-selection
-- axis: one recorded verdict compares two model routes on the project's own
-- tool assembly against the shipped selection golden pack, carrying the
-- per-sample drift pairs plus the three measured rates (tool choice, argument
-- shape, silence honesty) in the note. The pass line and admission semantics of
-- the promotion gate are untouched: it still reads only the template axis, so a
-- selection row never feeds a behaviour admission verdict.
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

ALTER TABLE tp_ai_golden_drift_verdict
    DROP CONSTRAINT IF EXISTS ck_golden_drift_kind;

ALTER TABLE tp_ai_golden_drift_verdict
    ADD CONSTRAINT ck_golden_drift_kind CHECK (
        comparison_kind IN ('template', 'route', 'head', 'pipeline', 'selection'));

COMMENT ON COLUMN tp_ai_golden_drift_verdict.comparison_kind IS
    'comparison axis: template=same model, two template versions (the promotion gate reads only this axis) '
    'route=one template through two model routes head=old vs new assembler head '
    'pipeline=document->requirements->cases against the pinned golden annotation set '
    'selection=intent selection through two model routes against the selection golden pack '
    '(tool choice, argument shape and silence honesty ride the note); non-template axes keep their '
    'subjects in control_ref/candidate_ref and record 0 in the version id columns';
