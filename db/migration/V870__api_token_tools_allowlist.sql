-- Tool-level allowlist per API token (reported gap: tool face was all-or-nothing
-- once a scope family was granted). NULL keeps the previous behaviour: the
-- scope expansion alone decides which tools the token may call.
ALTER TABLE tp_api_token ADD COLUMN IF NOT EXISTS tools VARCHAR(2000);

COMMENT ON COLUMN tp_api_token.tools IS
    'Comma-separated registered MCP tool names the token may call; NULL = full scope-expanded set';
