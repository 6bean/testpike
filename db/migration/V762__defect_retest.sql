-- Defect retest lineage: the latest retest plan and the conclusion timeline.
-- No new table: the retest batch itself is an ordinary plan (tp_exec_plan) and
-- both columns only record the lineage from the defect side.
ALTER TABLE tp_defect ADD COLUMN retest_plan_id BIGINT;
ALTER TABLE tp_defect ADD COLUMN retest_history_json TEXT;

COMMENT ON COLUMN tp_defect.retest_plan_id IS
    'Latest retest plan (tp_exec_plan id); null when the defect was never retested';
COMMENT ON COLUMN tp_defect.retest_history_json IS
    'Retest conclusion timeline, newest first, capped by the service; null when no conclusion recorded';
