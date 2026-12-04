-- Backfill sweep of orphaned pending linkage-impact rows.
-- Root cause: the urge scan's private ownership table knew only two of the
-- six ledger upstream kinds (117 rows type-table drift) and no object
-- deletion path finalized the impact ledger (129+ rows orphaned). Both are
-- fixed in code (single-source ownership + LinkageImpactOrphanSweeper);
-- this migration closes the existing backlog once, with exactly the sweep
-- predicate so the scheduled backstop and this replay never disagree.
-- Idempotent: rows already at the consumed terminal drop out of the
-- predicate, so replaying this file on any database changes zero rows.
UPDATE tp_linkage_impact i
SET status = 4, consumed_at = now()
WHERE i.consumed_at IS NULL AND i.status IN (1, 2, 3)
  AND i.upstream_object_type = 'case'
  AND NOT EXISTS (SELECT 1 FROM tp_test_case t WHERE t.id = i.upstream_object_id);

UPDATE tp_linkage_impact i
SET status = 4, consumed_at = now()
WHERE i.consumed_at IS NULL AND i.status IN (1, 2, 3)
  AND i.upstream_object_type = 'requirement'
  AND NOT EXISTS (SELECT 1 FROM tp_requirement t WHERE t.id = i.upstream_object_id);

UPDATE tp_linkage_impact i
SET status = 4, consumed_at = now()
WHERE i.consumed_at IS NULL AND i.status IN (1, 2, 3)
  AND i.upstream_object_type = 'doc'
  AND NOT EXISTS (SELECT 1 FROM tp_document t WHERE t.id = i.upstream_object_id);

UPDATE tp_linkage_impact i
SET status = 4, consumed_at = now()
WHERE i.consumed_at IS NULL AND i.status IN (1, 2, 3)
  AND i.upstream_object_type = 'api_spec'
  AND NOT EXISTS (SELECT 1 FROM tp_api_spec t WHERE t.id = i.upstream_object_id);

UPDATE tp_linkage_impact i
SET status = 4, consumed_at = now()
WHERE i.consumed_at IS NULL AND i.status IN (1, 2, 3)
  AND i.upstream_object_type = 'mock'
  AND NOT EXISTS (SELECT 1 FROM tp_mock_stub t WHERE t.id = i.upstream_object_id);

UPDATE tp_linkage_impact i
SET status = 4, consumed_at = now()
WHERE i.consumed_at IS NULL AND i.status IN (1, 2, 3)
  AND i.upstream_object_type = 'perf_scenario'
  AND NOT EXISTS (SELECT 1 FROM tp_perf_scenario t WHERE t.id = i.upstream_object_id);
