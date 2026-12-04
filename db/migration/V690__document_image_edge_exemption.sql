-- Migration: written exemption for the document image asset channel.
-- Why this row exists: the upload-format extension batch added
--   tp_document_image with a foreign key onto tp_document, and the live
--   orphan-edge census (pg_constraint against the edge ledger) now sees an
--   armed member (doc) cited by a table no ledger row names. The image rows
--   are derived assets: the harvester rewrites them whenever the document is
--   re-parsed, deleting a document cascade-drops them, and their transcription
--   state is disclosed through the extraction preview instead of the change
--   bus. Propagating a per-row stale mark for regenerated binary-asset
--   receipts would add noise without new information, so the correct ledger
--   shape is a design-time exemption with a written reason — the same family
--   as the derived-rebuild rows (chunk / preview / doc-extract) and the
--   doc->doc_change_analysis precedent.
-- Coverage spelling note: the scan resolves the referencing table itself, so
--   the bare downstream name below covers the pair under the one rule.
-- Idempotent replay: the row is keyed by edge_key and conflict-do-nothing.

INSERT INTO tp_change_linkage
    (edge_key, upstream_object_type, downstream_object_type, detector_kind,
     detector_ref, trigger_field_predicate, disposition_strategy, risk_level,
     exempt, exempt_reason, edge_note)
VALUES
('doc->document_image', 'doc', 'document_image', 3, NULL, NULL, 'exempt', 1, 1,
 'Document image rows are harvested and rewritten by the parse pipeline whenever the document is (re)parsed; the asset itself is a regenerable receipt whose staleness is surfaced through the extraction preview, so no bus detector is armed for this table',
 'tp_document_image.document_id cites tp_document; rows are cascade-dropped with the document and re-harvested on every parse run')
ON CONFLICT (edge_key) DO NOTHING;
