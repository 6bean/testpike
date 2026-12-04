-- Document set: a user-named bundle of documents inside one project, so a
-- requirement spread over several .docx files plus external prototype
-- pictures can later be extracted, matched and merged as one unit
-- (extension-round joint extraction builds on this grouping).
-- Before this table every upload lived on its own and cross-document
-- anchoring had no scope to group by. tp_document.set_id stays NULL for
-- every pre-existing row, so the single-document path keeps byte-identical
-- behaviour; deleting a set detaches its documents (SET NULL) instead of
-- cascading into them. Names are not forced unique per project - the set id
-- is the grouping key, and rejecting a duplicate name would only punish a
-- user who organises two phases under the same title.
CREATE TABLE IF NOT EXISTS tp_doc_set (
    id          BIGSERIAL PRIMARY KEY,
    project_id  BIGINT       NOT NULL,
    name        VARCHAR(255) NOT NULL,
    note        VARCHAR(1000),
    created_at  TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP    NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_tp_doc_set_project ON tp_doc_set (project_id);

ALTER TABLE tp_document
    ADD COLUMN IF NOT EXISTS set_id BIGINT REFERENCES tp_doc_set (id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_document_set ON tp_document (set_id);

COMMENT ON TABLE tp_doc_set IS 'User-named bundle of documents in one project; joint extraction and cross-document linking group by this id (extension-round data model).';
COMMENT ON COLUMN tp_doc_set.project_id IS 'Owning project, same shape as tp_document.project_id (scope key for lists and permission intersection).';
COMMENT ON COLUMN tp_doc_set.note IS 'Free-text description of what the bundle covers; NULL when the user left it blank.';
COMMENT ON COLUMN tp_document.set_id IS 'Owning document set; NULL means the document lives on its own and the single-document path is unchanged. Deleting the set detaches rather than deletes.';
