-- Migration V855: settle the shipped residual corpus into an extracted generation.
-- Why: V854 seeds the coverage ledger and the thin chunks, but leaves the demo
-- document row in the "parsed, never extracted" shape (status=1, no generation
-- token, no preview rows). Two read doors then make the residual face
-- unreachable on every fresh slot:
--   * DocumentExtractionServiceImpl.extraction resolves the pending steps
--     through the document's CURRENT generation token
--     (readPendingGapRows returns nothing while tp_document.extract_token is
--     null), and
--   * ExtractPreviewDialog renders the coverage-gap banner only for the
--     extracted state, so a status=1 document opens the start-extraction face.
-- The banner journey therefore derived its anchors from the ledger yet saw no
-- banner. This migration moves the same demo document to the shape a real run
-- leaves behind: extracted status, a generation token equal to the seeded
-- ledger row, and one landed preview row per done ledger step so the table,
-- the banner chips and the directed-supplement door are all reachable.
--
-- Idempotent: the UPDATE is guarded (only rows that are not aligned yet are
-- rewritten, user-adjusted values are never clobbered) and a no-op when the
-- V854 document row is absent. Flyway not enabled: apply manually per slot,
-- upgrades replay db/migration.

UPDATE tp_document d
   SET status = 4,
       extract_token = l.extract_token,
       extraction_json = '[{"id":985000101,"title":"归档用例保留历史执行记录","acceptanceCriteria":"用例归档后不再参与执行计划派发，其历史执行记录仍可查询","chapter":"样例章节甲","confidence":0.92,"selected":true,"requirementId":null,"evidence":"归档用例不再参与执行计划派发但保留历史记录","chunkId":985000011},{"id":985000102,"title":"执行器注册后按标签派发任务","acceptanceCriteria":"执行器启动后向平台注册心跳，平台按标签派发脚本任务，执行结果回传后写入执行记录","chapter":"样例章节丁","confidence":0.90,"selected":true,"requirementId":null,"evidence":"执行器注册心跳后按标签派发任务","chunkId":985000014},{"id":985000103,"title":"评审工作台支持批准驳回与转派","acceptanceCriteria":"草稿用例进入评审队列，评审人可批准、驳回或转派，状态变更留有审计记录","chapter":"样例章节戊","confidence":0.88,"selected":true,"requirementId":null,"evidence":"评审工作台支持批准驳回与转派","chunkId":985000015},{"id":985000104,"title":"用量超预算后任务排队可人工放行","acceptanceCriteria":"按模型分桶统计调用用量，超出预算后新任务排队并可人工放行","chapter":"样例章节己","confidence":0.86,"selected":true,"requirementId":null,"evidence":"用量超预算后新任务排队并可人工放行","chunkId":985000016}]'::jsonb,  -- no-cjk-keep: shipped demo corpus rows echo the seeded chapter wording
       updated_at = now()
  FROM tp_doc_extract_ledger l
 WHERE d.id = 985000002
   AND l.document_id = d.id
   AND l.id = (SELECT max(x.id) FROM tp_doc_extract_ledger x
               WHERE x.document_id = d.id)
   AND (d.status IS DISTINCT FROM 4
        OR d.extract_token IS DISTINCT FROM l.extract_token
        OR d.extraction_json IS NULL);
