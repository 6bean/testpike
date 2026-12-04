-- Migration: reattachment door for requirement anchors whose source document is gone.
-- A deleted or re-uploaded document leaves tp_requirement.source_anchor pointing at
-- rows that no longer exist. The ledger rows written at delete time carried no
-- disposition state, so nothing could tell an open loss from a repaired one. The
-- repair surface re-locates the evidence text inside the target document's current
-- chunks and records the outcome here: resolved_at marks the loss closed,
-- reanchored_to names the document the anchor now points at, reanchor_reason names
-- the strategy that matched. Replay is safe (ADD COLUMN IF NOT EXISTS).
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

ALTER TABLE tp_requirement_anchor_audit
    ADD COLUMN IF NOT EXISTS resolved_at     TIMESTAMP,
    ADD COLUMN IF NOT EXISTS reanchored_to   BIGINT,
    ADD COLUMN IF NOT EXISTS reanchor_reason VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_requirement_anchor_audit_open
    ON tp_requirement_anchor_audit (requirement_id) WHERE resolved_at IS NULL;

COMMENT ON COLUMN tp_requirement_anchor_audit.resolved_at IS
    'When the dangling anchor was reattached; NULL means the loss is still open';
COMMENT ON COLUMN tp_requirement_anchor_audit.reanchored_to IS
    'Document id the anchor now points at after a successful reattachment';
COMMENT ON COLUMN tp_requirement_anchor_audit.reanchor_reason IS
    'Which locator matched: evidence-contained, chapter-sequence or similarity';

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.requirement.reanchor-similarity-threshold', '0.6', '系统', 'string', 0,
 '需求点原文重新关联的相似度阈值（默认 0.6，允许 0.3~0.95）：原文逐字包含与章节邻近两种定位都落空时，按分块文本与入库证据的字面重合度比较，达到该值即视为找到原文。调高判定更严格，调低更宽松；保存即生效，下一次重新关联使用新值。')
ON CONFLICT (config_key) DO NOTHING;
