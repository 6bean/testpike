-- Migration: golden annotation pack persistence (XF batch, golden-set replay upgrade).
-- A pack pins one project's in-scope requirements and cases at build time so a
-- later pipeline replay can be scored against the EXACT annotation set it was
-- trained on, not against a drifting live table. Versions are append-only:
-- rebuilding after an edit lands pack_version = latest + 1 and never rewrites
-- the previous row, keeping every historical verdict reproducible.
-- Item inclusion reuses the live listing predicate (deleted = 0 and the
-- retired status excluded, RequirementServiceImpl same-source), and the
-- normalized title column stores the scorer's own normalization form
-- (GoldenPipelineStatistics.normalize) so pack digest and replay matching can
-- never drift into two different "same title" rules.
-- No FK on project_id on purpose: the pack is an audit ledger that must
-- outlive project deletion.
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

CREATE TABLE IF NOT EXISTS tp_ai_golden_pack (
    id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id              BIGINT       NOT NULL,
    pack_name               VARCHAR(120) NOT NULL,
    pack_version            INT          NOT NULL,
    snapshot_digest         CHAR(64)     NOT NULL,
    requirement_total       INT          NOT NULL,
    case_total              INT          NOT NULL,
    material_document_total INT          NOT NULL,
    note                    VARCHAR(500),
    created_at              TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uk_golden_pack_version UNIQUE (project_id, pack_name, pack_version)
);

CREATE INDEX IF NOT EXISTS idx_golden_pack_project_name
    ON tp_ai_golden_pack (project_id, pack_name);

CREATE TABLE IF NOT EXISTS tp_ai_golden_pack_item (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pack_id          BIGINT      NOT NULL REFERENCES tp_ai_golden_pack(id) ON DELETE CASCADE,
    entry_kind       VARCHAR(16) NOT NULL,
    source_id        BIGINT      NOT NULL,
    title            VARCHAR(300),
    normalized_title VARCHAR(300),
    CONSTRAINT ck_golden_pack_item_kind CHECK (entry_kind IN ('requirement', 'case')),
    CONSTRAINT uk_golden_pack_item UNIQUE (pack_id, entry_kind, source_id)
);

CREATE INDEX IF NOT EXISTS idx_golden_pack_item_pack
    ON tp_ai_golden_pack_item (pack_id);
