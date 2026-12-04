-- Assertion-validity mutation check (A1): book the
-- invalid-assertion account on the generalized fidelity ledger instead of a
-- second ledger table. The ledger was already made plane-neutral (V473
-- ref_id/run_id/task_type, V543 per-plane anchors); this face adds the
-- typed columns the assertion-probe plane reads, following the same
-- "add explicit typed columns, never overload" precedent.
-- One row per perturbation probe note relayed by the executor:
-- * probe_applied marks the rows whose rewrite actually landed;
-- * probe_killed settles the verdict: the targeted assertion flipped red
--   under the perturbation (1, the assertion pins its data) or the case
--   still passed (0, an invalid assertion counted against the kill rate);
--   NULL for unapplied rows, which carry no verdict;
-- * probe_reason keeps honest no-ops machine-readable;
-- * probe_seq keeps the relay order join key.
-- Lifetime (R57): probe_task_id cascades with tp_exec_task retention.
-- ref_case_id stays deliberately FK-free (element_id precedent): a case
-- retired after the run must never destroy historical verdicts.
ALTER TABLE tp_doc_extract_fidelity
    ADD COLUMN IF NOT EXISTS ref_case_id   BIGINT,
    ADD COLUMN IF NOT EXISTS probe_task_id BIGINT,
    ADD COLUMN IF NOT EXISTS probe_family  VARCHAR(32),
    ADD COLUMN IF NOT EXISTS probe_path    VARCHAR(256),
    ADD COLUMN IF NOT EXISTS probe_target  INT,
    ADD COLUMN IF NOT EXISTS probe_seq     INT,
    ADD COLUMN IF NOT EXISTS probe_applied SMALLINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS probe_killed  SMALLINT,
    ADD COLUMN IF NOT EXISTS probe_reason  VARCHAR(32);

ALTER TABLE tp_doc_extract_fidelity
    DROP CONSTRAINT IF EXISTS tp_doc_extract_fidelity_probe_task_fkey;
ALTER TABLE tp_doc_extract_fidelity
    ADD CONSTRAINT tp_doc_extract_fidelity_probe_task_fkey
    FOREIGN KEY (probe_task_id) REFERENCES tp_exec_task(id) ON DELETE CASCADE;

-- The generation-scoped uniqueness of the extraction planes becomes a
-- partial index (the probe plane books several rows per run, discriminated
-- by probe_seq); every existing non-probe row keeps byte-identical
-- protection. Dropping the unconditional index happens only after the
-- replacing partial indexes exist in the same transaction.
DROP INDEX IF EXISTS uq_doc_extract_fidelity_probe_row;
CREATE UNIQUE INDEX IF NOT EXISTS uq_doc_extract_fidelity_probe_row
    ON tp_doc_extract_fidelity (ref_id, run_id, probe_seq)
    WHERE task_type = 'assert-perturb';
DROP INDEX IF EXISTS uq_doc_extract_fidelity_generation;
CREATE UNIQUE INDEX IF NOT EXISTS uq_doc_extract_fidelity_generation
    ON tp_doc_extract_fidelity (ref_id, run_id)
    WHERE task_type <> 'assert-perturb';

COMMENT ON TABLE  tp_doc_extract_fidelity IS 'Shared quality ledger: extraction fidelity faces (doc-extract / spec-extract / qa-gen, reconciled against tp_ai_call_log at the single call seam) plus the assertion-validity probe face (task_type=assert-perturb, one row per perturbation probe note)';
COMMENT ON COLUMN tp_doc_extract_fidelity.ref_case_id   IS 'Assertion-probe plane anchor: the tested case id; FK-free on purpose so case retirement never destroys historical verdicts (element_id precedent)';
COMMENT ON COLUMN tp_doc_extract_fidelity.probe_task_id IS 'Exec task that carried the probe run; cascades with task retention (R57 terminal deletion)';
COMMENT ON COLUMN tp_doc_extract_fidelity.probe_family  IS 'Perturbation family under test (field_null / boundary_flip / precision_trunc / status_tamper / array_clear)';
COMMENT ON COLUMN tp_doc_extract_fidelity.probe_path    IS 'Response path the rewrite targeted ($.status for status_tamper); NULL for honest no-ops that found no target';
COMMENT ON COLUMN tp_doc_extract_fidelity.probe_target  IS 'Assertion row index the orchestrator joined this probe to; NULL when the note carries no join key';
COMMENT ON COLUMN tp_doc_extract_fidelity.probe_seq     IS 'Relay order of the note within its task (join key keeping one row per spec, in spec order)';
COMMENT ON COLUMN tp_doc_extract_fidelity.probe_applied IS '1 = the perturbation actually rewrote the response (only these rows carry a verdict); 0 = honest no-op with probe_reason';
COMMENT ON COLUMN tp_doc_extract_fidelity.probe_killed  IS 'Verdict of one applied probe: 1 = assertion flipped red under the perturbation, 0 = still passed (invalid assertion), NULL = not applied';
COMMENT ON COLUMN tp_doc_extract_fidelity.probe_reason  IS 'Machine-readable no-op reason (disabled / unknown-family / family-off / over-cap / body-not-json / no-target / path-not-found)';
