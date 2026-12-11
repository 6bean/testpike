-- Align three execution/report reads with the dialog door so their visible range equals the
-- page contract, then open them. The per-line evidence is registered in the change-eval
-- verdict table (execution/report door alignment recon).
--
-- Rows 228 (batch verdict) and 918 (batch process runs) take the same row-anchor shape the
-- batch detail rows already ship (80-84): the door resolves the batch row through
-- BatchRowProjectLookup and applies the identical membership check every other anchored read
-- goes through, administrators pass, non-members are refused.
-- Row 885 (program overview) needs no row anchor: the core service filters inside
-- ProgramOverviewServiceImpl through the same visible-project source the page chain uses, and
-- the door call carries the real operator, so the alignment lives in the service itself.
--
-- The report-center list (384) and detail (385) deliberately stay closed: each carries one
-- unmet precondition (the page-side unfiltered branch must land in core; the report row
-- bridge does not exist yet). Flipping them without that evidence would widen the visible
-- range beyond the page, which the governance catalog exists to prevent.
--
-- Replay safety: each statement pins its row by id and only rewrites rows that are still
-- unaligned; re-running is a no-op. Verification: ExecutionReportDoorAlignmentGovernanceTest
-- (live table readback, both flipped and still-closed directions) plus the
-- tools/verification/l3-mcp-exec-report-face.py live probe on the transport door.

UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       row_owner_entity = 'batch',
       row_owner_id_param = 'id',
       exclude_reason = NULL,
       updated_at = now()
 WHERE id = 228
   AND (reachable = 0 OR scope_verified = 0);

UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       row_owner_entity = 'batch',
       row_owner_id_param = 'id',
       exclude_reason = NULL,
       updated_at = now()
 WHERE id = 918
   AND (reachable = 0 OR scope_verified = 0);

UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       exclude_reason = NULL,
       updated_at = now()
 WHERE id = 885
   AND (reachable = 0 OR scope_verified = 0);
