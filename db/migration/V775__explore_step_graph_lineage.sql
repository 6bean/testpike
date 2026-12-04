-- Explore graph lineage segment: each explore step is one node of a goal/fact/
-- finding/anchor graph; an edge records how the node descends from a parent
-- step. Narrow columns are chosen over a JSONB blob because lineage reads
-- (ancestor walk, per-kind counts, anchor coverage) filter and join on these
-- values; the free-form step payload columns stay untouched.
-- No new table and no new state machine: the goal node remains the session
-- row, findings remain the anomaly ledger rows, anchors remain the verified
-- element ledger rows; this segment only adds the lineage edge on the step row.

ALTER TABLE tp_explore_step ADD COLUMN IF NOT EXISTS node_kind VARCHAR(16);
ALTER TABLE tp_explore_step ADD COLUMN IF NOT EXISTS edge_kind VARCHAR(16);
ALTER TABLE tp_explore_step ADD COLUMN IF NOT EXISTS parent_seq INT;
ALTER TABLE tp_explore_step ADD COLUMN IF NOT EXISTS anchor_ref VARCHAR(500);

ALTER TABLE tp_explore_step DROP CONSTRAINT IF EXISTS ck_explore_step_node_kind;
ALTER TABLE tp_explore_step
    ADD CONSTRAINT ck_explore_step_node_kind
    CHECK (node_kind IS NULL OR node_kind IN ('goal', 'fact', 'finding', 'anchor'));

ALTER TABLE tp_explore_step DROP CONSTRAINT IF EXISTS ck_explore_step_edge_kind;
ALTER TABLE tp_explore_step
    ADD CONSTRAINT ck_explore_step_edge_kind
    CHECK (edge_kind IS NULL OR edge_kind IN ('spawns', 'yields', 'proves'));

ALTER TABLE tp_explore_step DROP CONSTRAINT IF EXISTS ck_explore_step_parent_seq;
ALTER TABLE tp_explore_step
    ADD CONSTRAINT ck_explore_step_parent_seq
    CHECK (parent_seq IS NULL OR (parent_seq >= 1 AND parent_seq < seq));

COMMENT ON COLUMN tp_explore_step.node_kind IS
    'Graph node kind of this step: goal (session objective), fact (observed page/state), finding (anomaly booked during the walk), anchor (verified element ledger anchor). NULL for steps written before the lineage slice.';
COMMENT ON COLUMN tp_explore_step.edge_kind IS
    'How this node descends from parent_seq: spawns (objective or fact opens the next fact), yields (a fact produces a finding), proves (a fact or finding proves an anchor).';
COMMENT ON COLUMN tp_explore_step.parent_seq IS
    'Sequence number of the parent step in the same session; NULL means the node hangs directly off the session goal.';
COMMENT ON COLUMN tp_explore_step.anchor_ref IS
    'Anchor reference (page URL plus element locator) for anchor nodes, and the proven anchor for proves edges.';

CREATE INDEX IF NOT EXISTS idx_explore_step_node_kind
    ON tp_explore_step (session_id, node_kind);
CREATE INDEX IF NOT EXISTS idx_explore_step_parent
    ON tp_explore_step (session_id, parent_seq);
