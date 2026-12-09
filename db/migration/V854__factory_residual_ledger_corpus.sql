-- Migration V854: factory residual extraction-ledger corpus.
-- Why: the extraction-gap banner journey (frontend/tests/e2e/
-- test_extract_residual_banner_journey.py) derives its document/chunk triple
-- from the slot's live tp_doc_extract_ledger rows, but the residual wording is
-- only ever produced by a real extraction run against a thin chapter. Fresh
-- slots (and this project's dev database) carried no such row for four
-- acceptance rounds, so the journey could only honest-refuse. This seed ships
-- one self-contained demo corpus so every fresh init has a drivable residual
-- ledger without replaying the pipeline.
--
-- Shape contract (single source of wording = ai-service DocExtractLedgerStore):
-- each step title is the chunk-id marker used by the product ledger, the
-- pending residual steps carry the residual-chapter sentence with the
-- zero-entry tail verbatim, and a done step carries its citation evidence.
-- The step titles join to the pinned chunk ids below, so those primary keys
-- are literals by design -- renumbering one side alone breaks the join.
--
-- Content is synthetic demo text (no real uploaded document ships here,
-- open-source zero-leak rule).
--
-- Idempotent: fixed primary keys with ON CONFLICT DO NOTHING (identity tables
-- are written with OVERRIDING SYSTEM VALUE); the backing sequences are
-- advanced forward only (never rewound) so replay is free and runtime rows
-- never collide with the pinned ids.
-- Flyway not enabled: apply manually per slot, upgrades replay db/migration.
-- Usage: docker exec -i testpike-postgres psql -U testpike -d testpike < db/migration/V854__factory_residual_ledger_corpus.sql

-- ── 1. owner project (dedicated demo row, never a shared demo project) ──
INSERT INTO tp_project (id, name, code, status) OVERRIDING SYSTEM VALUE
VALUES (985000001, '残账语料示例', 'DEMO-RESIDUAL-1', 1)  -- no-cjk-keep: shipped demo corpus name
ON CONFLICT DO NOTHING;

-- ── 2. parsed sample document (6 chunks, two thin chapters stay uncovered) ──
INSERT INTO tp_document (id, project_id, name, file_type, file_hash,
                         status, chunk_count, doc_category,
                         use_for_extraction, use_in_case_prompt, use_in_grounding)
OVERRIDING SYSTEM VALUE
VALUES (985000002, 985000001,
        'residual-corpus-sample.md', 'markdown', 'v854-seed-residual-hash',
        1, 6, 'TEST_SPEC', true, true, true);

INSERT INTO tp_document_chunk (id, document_id, chapter, seq, content, token_est) OVERRIDING SYSTEM VALUE
VALUES
(985000011, 985000002, '样例章节甲', 1, '样例章节甲记录一条常规规则：测试平台应支持用例的创建、编辑与归档，归档后的用例不再参与执行计划派发，但保留历史执行记录用于统计。', 90),  -- no-cjk-keep: synthetic demo corpus shipped to fresh slots
(985000012, 985000002, '样例章节乙', 2, '样例章节乙仅有一句占位说明：后续补充。', 22),  -- no-cjk-keep: synthetic demo corpus shipped to fresh slots
(985000013, 985000002, '样例章节丙', 3, '样例章节丙同样为薄块占位：待补充细则。', 26),  -- no-cjk-keep: synthetic demo corpus shipped to fresh slots
(985000014, 985000002, '样例章节丁', 4, '样例章节丁说明执行器注册流程：执行器启动后向平台注册心跳，平台按标签派发脚本任务，执行结果回传后写入执行记录。', 95),  -- no-cjk-keep: synthetic demo corpus shipped to fresh slots
(985000015, 985000002, '样例章节戊', 5, '样例章节戊说明评审工作台：草稿用例进入评审队列，评审人可批准、驳回或转派，状态变更留有审计记录。', 88),  -- no-cjk-keep: synthetic demo corpus shipped to fresh slots
(985000016, 985000002, '样例章节己', 6, '样例章节己说明成本预算：按模型分桶统计调用用量，超出预算后新任务排队并可人工放行。', 82)  -- no-cjk-keep: synthetic demo corpus shipped to fresh slots
ON CONFLICT DO NOTHING;

-- ── 3. latest extraction ledger for the document; the residual note wording
--        is copied verbatim from the product's ledger store and the step
--        titles join to the pinned chunk ids above ──
INSERT INTO tp_doc_extract_ledger (id, document_id, extract_token, steps_json, revision)
VALUES (985000021, 985000002, 'v854-seed-residual-corpus',
'[{"title":"块#985000011","state":"done","evidence":"1 条需求点引用：归档用例不再参与执行计划派发但保留历史记录","note":""},{"title":"块#985000012","state":"pending","evidence":"","note":"残账章节：样例章节乙；未提取任何条目"},{"title":"块#985000013","state":"pending","evidence":"","note":"残账章节：样例章节丙；未提取任何条目"},{"title":"块#985000014","state":"done","evidence":"1 条需求点引用：执行器注册心跳后按标签派发任务","note":""},{"title":"块#985000015","state":"done","evidence":"1 条需求点引用：评审工作台支持批准驳回与转派","note":""},{"title":"块#985000016","state":"done","evidence":"1 条需求点引用：用量超预算后新任务排队并可人工放行","note":""}]'::jsonb::text, 1)  -- no-cjk-keep: product ledger wording shipped as demo corpus
ON CONFLICT DO NOTHING;

-- ── 4. advance the id sequences past the pinned ids, forward only ──
DO $$
DECLARE
    rec RECORD;
    seq TEXT;
    top BIGINT;
BEGIN
    FOR rec IN
        SELECT 'tp_project'::text AS tbl
        UNION ALL SELECT 'tp_document'
        UNION ALL SELECT 'tp_document_chunk'
        UNION ALL SELECT 'tp_doc_extract_ledger'
    LOOP
        seq := pg_get_serial_sequence(rec.tbl, 'id');
        IF seq IS NULL THEN
            CONTINUE;
        END IF;
        EXECUTE format('SELECT MAX(id) FROM %I', rec.tbl) INTO top;
        IF top IS NOT NULL THEN
            EXECUTE format(
                'SELECT setval(%L, GREATEST((SELECT last_value FROM %s), $1), true)',
                seq, seq) USING top;
        END IF;
    END LOOP;
END $$;
