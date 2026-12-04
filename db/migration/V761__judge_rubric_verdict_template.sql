-- Rubric verdict template selector: a rubric either scores dimensions directly
-- (default) or asks the judge to decompose every assertion into atomic
-- sub-questions that each carry a verbatim anchor. The run snapshot carries the
-- value forward so a finished run keeps replaying with the template it was
-- graded under.
ALTER TABLE tp_judge_rubric
    ADD COLUMN IF NOT EXISTS verdict_template VARCHAR(40) NOT NULL DEFAULT 'direct';

ALTER TABLE tp_judge_rubric
    DROP CONSTRAINT IF EXISTS ck_judge_rubric_verdict_template;

ALTER TABLE tp_judge_rubric
    ADD CONSTRAINT ck_judge_rubric_verdict_template
        CHECK (verdict_template IN ('direct', 'decomposed-evidence'));

COMMENT ON COLUMN tp_judge_rubric.verdict_template IS 'Verdict template: direct scoring, or decomposed-evidence where each dimension is split into anchored sub-questions';
