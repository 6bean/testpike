ALTER TABLE tp_vision_material ADD COLUMN IF NOT EXISTS run_id BIGINT;
ALTER TABLE tp_vision_material ADD COLUMN IF NOT EXISTS context_json TEXT;
CREATE INDEX IF NOT EXISTS idx_tp_vision_material_run_id ON tp_vision_material (run_id);

COMMENT ON COLUMN tp_vision_material.run_id IS 'Vision ledger row this payload was archived for; null for rows archived before the link existed';
COMMENT ON COLUMN tp_vision_material.context_json IS 'Bounded JSON of the face input context, so a re-run rebuilds the same request from the archived picture';
