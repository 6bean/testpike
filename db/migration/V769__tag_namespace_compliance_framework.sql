-- V768: tag namespace split and compliance framework associations.
--
-- The tag dictionary keeps two namespaces: project business tags (1) and
-- compliance framework tags (2). Framework entries ship with the product and
-- live in the system bucket (project_id = 0), so every project reads them
-- without per-project setup (same two-bucket posture as the system asset
-- tables) and a business tag may reuse a framework name without colliding.
--
-- Requirement points and evaluation sets need their own association tables:
-- neither is a test case, so tp_case_tag cannot carry the link, and an
-- evaluation set is keyed by (name, version) with no entity row of its own.
-- Association rows stay scope-free of foreign keys on purpose (same shape as
-- tp_case_tag) so fixture teardown and system-bucket rows never dead-lock.

ALTER TABLE tp_tag_dict
    ADD COLUMN IF NOT EXISTS namespace SMALLINT NOT NULL DEFAULT 1;

COMMENT ON COLUMN tp_tag_dict.namespace IS
    'Tag namespace: 1=project business tags, 2=compliance framework tags';

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_tag_dict_namespace') THEN
        ALTER TABLE tp_tag_dict
            ADD CONSTRAINT ck_tag_dict_namespace CHECK (namespace IN (1, 2));
    END IF;
END $$;

-- The name-uniqueness key gains the namespace dimension; the old key would
-- refuse a project tag that happens to reuse a framework name.
ALTER TABLE tp_tag_dict DROP CONSTRAINT IF EXISTS uk_tag_dict_project_name;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'uk_tag_dict_project_namespace_name') THEN
        ALTER TABLE tp_tag_dict
            ADD CONSTRAINT uk_tag_dict_project_namespace_name UNIQUE (project_id, namespace, name);
    END IF;
END $$;

COMMENT ON CONSTRAINT uk_tag_dict_project_namespace_name ON tp_tag_dict IS
    'Tag name is unique inside one project and one namespace (idempotent seeding anchor)';

CREATE INDEX IF NOT EXISTS idx_tag_dict_project_namespace ON tp_tag_dict (project_id, namespace);

CREATE TABLE IF NOT EXISTS tp_requirement_tag (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    requirement_id BIGINT    NOT NULL,
    tag_id         BIGINT    NOT NULL,
    project_id     BIGINT    NOT NULL,
    created_at     TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_requirement_tag UNIQUE (requirement_id, tag_id)
);
CREATE INDEX IF NOT EXISTS idx_requirement_tag_tag ON tp_requirement_tag (tag_id);
CREATE INDEX IF NOT EXISTS idx_requirement_tag_project ON tp_requirement_tag (project_id);

COMMENT ON TABLE tp_requirement_tag IS
    'Requirement point tag association; project_id pins the owning project so compliance lookups never cross project boundaries';
COMMENT ON CONSTRAINT uk_requirement_tag ON tp_requirement_tag IS
    'One requirement carries a given tag at most once (idempotent pin)';

CREATE TABLE IF NOT EXISTS tp_judge_evalset_tag (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    evalset_name   VARCHAR(100) NOT NULL,
    evalset_version INT         NOT NULL,
    tag_id         BIGINT       NOT NULL,
    project_id     BIGINT       NOT NULL,
    created_at     TIMESTAMP    NOT NULL DEFAULT now(),
    CONSTRAINT uk_judge_evalset_tag UNIQUE (evalset_name, evalset_version, tag_id, project_id)
);
CREATE INDEX IF NOT EXISTS idx_judge_evalset_tag_tag ON tp_judge_evalset_tag (tag_id);
CREATE INDEX IF NOT EXISTS idx_judge_evalset_tag_project ON tp_judge_evalset_tag (project_id);

COMMENT ON TABLE tp_judge_evalset_tag IS
    'Evaluation set tag association; the set has no entity row, so the link keys on (set name, version) and pins the owning project';
COMMENT ON CONSTRAINT uk_judge_evalset_tag ON tp_judge_evalset_tag IS
    'One evaluation set version carries a given tag at most once per project (idempotent pin)';
