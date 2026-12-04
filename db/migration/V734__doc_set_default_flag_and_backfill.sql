-- Upload must never leave a document without set attribution (user report
-- 11-28: the upload dialog had no document-set choice at all). Structural
-- marker: at most one default set per project, enforced by a partial unique
-- index; the lazy server-side resolve-or-create path and this backfill
-- converge on the same row. Existing set-less documents are folded into the
-- per-project default set here (audit trail = the set note names the origin,
-- visible in the management drawer; nothing is silently dropped).
ALTER TABLE tp_doc_set
    ADD COLUMN IF NOT EXISTS is_default BOOLEAN NOT NULL DEFAULT FALSE;

COMMENT ON COLUMN tp_doc_set.is_default IS
    'Project default bundle: lazily routed upload target for set-less uploads; at most one row per project (partial unique index).';

CREATE UNIQUE INDEX IF NOT EXISTS ux_tp_doc_set_project_default
    ON tp_doc_set (project_id) WHERE is_default;

-- One default row per project that still owns unassigned documents.
INSERT INTO tp_doc_set (project_id, name, note, is_default)
SELECT DISTINCT d.project_id,
       '默认文档集', -- no-cjk-keep: business seed data (entity name value, zh-first), same source as DocSetServiceImpl DEFAULT_SET_NAME
       '系统自动创建：收纳本条迁移前未分组的文档', -- no-cjk-keep: business seed data (entity note value, zh-first)
       TRUE
FROM tp_document d
WHERE d.set_id IS NULL
  AND NOT EXISTS (
      SELECT 1 FROM tp_doc_set s
      WHERE s.project_id = d.project_id AND s.is_default
  );

-- Fold the set-less rows into their project default bundle.
UPDATE tp_document d
SET set_id = s.id,
    updated_at = now()
FROM tp_doc_set s
WHERE d.set_id IS NULL
  AND s.project_id = d.project_id
  AND s.is_default;
