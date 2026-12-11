-- Retire the endpoint facts the capability registry used to re-declare.
--
-- The registry is a one-to-one extension of the tool registry: it keeps the grant
-- scope, the confirmation mode, the page anchor and the exposure state, and joins
-- tp_tool by tool_id for the endpoint, the request schema and the write class.
-- Those four columns were seeded while the two registries were separate; the read
-- face now derives every one of them from the tool row and the live endpoint
-- catalog, so keeping them would leave a second copy free to drift.
--
-- Replay order keeps this safe: the seed and the tool back-fill run before this
-- file, so a fresh database still gets its rows, and only then loses the columns
-- that no longer have a consumer. Each drop is guarded, so re-running is a no-op.

ALTER TABLE tp_mcp_capability DROP COLUMN IF EXISTS method;
ALTER TABLE tp_mcp_capability DROP COLUMN IF EXISTS path;
ALTER TABLE tp_mcp_capability DROP COLUMN IF EXISTS request_schema;
ALTER TABLE tp_mcp_capability DROP COLUMN IF EXISTS write_flag;
