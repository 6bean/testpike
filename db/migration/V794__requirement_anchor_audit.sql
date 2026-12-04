-- Migration: disposition ledger for requirement anchors that point at a deleted document.
-- Deleting a document leaves tp_requirement.source_anchor.documentId dangling. The
-- requirement row must survive (humans keep maintaining it), so the anchor is neither
-- repointed nor cleared: each dangling anchor gets one audit row naming the original
-- document and the reason, and tp_requirement stays byte-identical. Recall history is
-- the point of the anchor, and a deleted row cannot be recovered while a ledger can.
-- The unique constraint makes a replay insert nothing, so this file is idempotent (R72).
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

CREATE TABLE IF NOT EXISTS tp_requirement_anchor_audit (
    id                 BIGSERIAL PRIMARY KEY,
    requirement_id     BIGINT      NOT NULL,
    anchor_document_id BIGINT      NOT NULL,
    reason             VARCHAR(64) NOT NULL,
    source             VARCHAR(32) NOT NULL DEFAULT 'backfill',
    recorded_at        TIMESTAMP   NOT NULL DEFAULT now(),
    CONSTRAINT uk_requirement_anchor_audit UNIQUE (requirement_id, anchor_document_id)
);

COMMENT ON TABLE tp_requirement_anchor_audit IS
    'Disposition ledger for requirement anchors whose source document no longer exists; append-only, audit surface';
COMMENT ON COLUMN tp_requirement_anchor_audit.requirement_id IS
    'Requirement row that still carries the dangling anchor';
COMMENT ON COLUMN tp_requirement_anchor_audit.anchor_document_id IS
    'Document id the anchor points at (row no longer present in tp_document)';
COMMENT ON COLUMN tp_requirement_anchor_audit.reason IS
    'Why the anchor has no source document; source-document-deleted is the only reason recorded at present';
COMMENT ON COLUMN tp_requirement_anchor_audit.source IS
    'How the row was produced: backfill for the stock pass, later values name the runtime path';
COMMENT ON COLUMN tp_requirement_anchor_audit.recorded_at IS
    'When the disposition row was recorded';

INSERT INTO tp_requirement_anchor_audit (requirement_id, anchor_document_id, reason, source)
SELECT r.id,
       (r.source_anchor ->> 'documentId')::bigint,
       'source-document-deleted',
       'backfill'
FROM tp_requirement r
         LEFT JOIN tp_document d
                   ON (r.source_anchor ->> 'documentId') ~ '^[0-9]+$'
                       AND d.id = (r.source_anchor ->> 'documentId')::bigint
WHERE (r.source_anchor ->> 'documentId') ~ '^[0-9]+$'
  AND d.id IS NULL
ON CONFLICT (requirement_id, anchor_document_id) DO NOTHING;
