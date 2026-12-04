-- Migration: explore sessions gain a clarification pause state.
--
-- A long-running explore session can stop mid-run to ask the user one question
-- and wait for the answer. That state is not an end state: the session resumes
-- on the answer, so the terminal set keeps its four values plus the cancel
-- value, and the new value joins them without changing any existing row.
--
-- Replay is convergent: the constraint is dropped by name first.

ALTER TABLE tp_explore_session DROP CONSTRAINT IF EXISTS ck_explore_session_status;
ALTER TABLE tp_explore_session
    ADD CONSTRAINT ck_explore_session_status CHECK (status IN (1, 2, 3, 4, 5, 6));
COMMENT ON COLUMN tp_explore_session.status IS
    '1=running 2=done 3=budget-stop 4=partial 5=cancelled 6=awaiting-answer (clarification pause; resumes on answer, budget rules unchanged)';
