-- Flip the report-center list read (row 384) onto the dialog door.
-- Evidence: the new core door component ReportCenterListScopeDoor reproduces the page chain's
-- three visibility tiers on the same shared membership decision the anchored rows already use
-- (ApiAccessRowOwnership.membershipProblem): an explicit scope goes through project membership,
-- a scope-less un-lensed cross-project list is administrator-only, and a program lens stays on
-- the visible-project intersection inside the service. The door's visible range now equals the
-- page contract, so this catalog row needs no row anchor of its own.
--
-- Deploy order note: the gate must be running in core before this flip is applied, because a
-- governance row takes effect immediately while the un-gated controller would still answer the
-- cross-project read to any door operator.
--
-- Replay safety: pins the row by id and only rewrites rows that are still unaligned;
-- re-running is a no-op. Verification: ExecutionReportDoorAlignmentGovernanceTest (live table
-- readback, both flipped and service-aligned directions) plus ReportCenterListScopeDoorTest
-- for the refusal tiers.

UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       exclude_reason = NULL,
       updated_at = now()
 WHERE id = 384
   AND (reachable = 0 OR scope_verified = 0);
