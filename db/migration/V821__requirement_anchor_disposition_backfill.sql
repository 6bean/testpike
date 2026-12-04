-- Migration: record a disposition row for every requirement anchor that already
-- dangles, so the orphan family falls back to zero and the gate keeps watching
-- only new losses. The runtime path (document-delete) records future rows; this
-- file covers the stock created before that path existed. The unique key makes a
-- replay insert nothing, so the file is idempotent (R72).
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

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
