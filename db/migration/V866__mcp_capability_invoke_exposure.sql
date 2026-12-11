-- Open the key-addressed route and align its request shape with what it actually runs.
--
-- Two corrections against the registration file, both idempotent and both needed on an
-- installation that already replayed it:
--
-- 1. The request shape keeps only the key and the inner argument bag. A data-changing capability
--    is answered with the tool name that executes it, so idempotency key and confirmation
--    reference belong on that tool call -- offering them here would advertise a channel that
--    never runs them.
-- 2. The route becomes exposed: the dispatch face that consumes the verdict now ships with this
--    segment, so the row may be advertised on the tool list.
--
-- Fresh installations get the same values from the registration file; this file makes the target
-- state reachable for databases that already applied it.

UPDATE tp_tool
SET input_schema = '{"type":"object","properties":{"capability_key":{"type":"string","description":"Stable key of the capability to call, as listed by list_capabilities."},"arguments":{"type":"object","description":"Arguments for the addressed capability, shaped by the request schema describe_capability returned."}},"required":["capability_key"]}'::jsonb,
    updated_at = CURRENT_TIMESTAMP
WHERE project_id IS NULL
  AND name = 'invoke_capability'
  AND input_schema IS DISTINCT FROM '{"type":"object","properties":{"capability_key":{"type":"string","description":"Stable key of the capability to call, as listed by list_capabilities."},"arguments":{"type":"object","description":"Arguments for the addressed capability, shaped by the request schema describe_capability returned."}},"required":["capability_key"]}'::jsonb;

UPDATE tp_mcp_capability
SET expose_status = 'exposed',
    updated_at = CURRENT_TIMESTAMP
WHERE capability_key = 'invoke_capability'
  AND expose_status IS DISTINCT FROM 'exposed';
