-- Flip the report-center detail read (row 385) onto the dialog door with a report row anchor.
-- Evidence: the new ReportRowProjectLookup bridge reproduces the page's two visibility tiers
-- (project rows guarded by membership through the shared door decision, global and program
-- scope rows administrator-only through the ADMIN_ONLY_ROW sentinel), so the door's visible
-- range now equals the page contract. The report-center list row (384) deliberately stays
-- closed: the page-side unfiltered branch has not landed in core yet.
--
-- Replay safety: pins the row by id and only rewrites rows that are still unaligned;
-- re-running is a no-op. Verification: ExecutionReportDoorAlignmentGovernanceTest (live table
-- readback, flipped and still-closed directions) plus ReportRowProjectLookupTest for the tiers.

UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       row_owner_entity = 'report',
       row_owner_id_param = 'id',
       exclude_reason = NULL,
       updated_at = now()
 WHERE id = 385
   AND (reachable = 0 OR scope_verified = 0);
