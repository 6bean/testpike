-- Migration: retrieval keywords on the tool catalog row.
-- The conversational catalog search matched only the tool name and the input
-- schema description, so a tool whose wording differs from the user's phrasing
-- was never found. This adds a free-form keyword array the owner registers on
-- the Tools page; the search reads it next to the existing text surfaces.
-- Empty array is the shipped default, so every existing row keeps its current
-- recall behaviour until someone adds keywords.
-- Flyway is not enabled; apply manually to the chain slot DB, then regenerate
-- db/schema-init.sql via tools/ops/gen_schema_init.sh.

ALTER TABLE tp_tool
    ADD COLUMN IF NOT EXISTS keywords JSONB NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE tp_tool
    DROP CONSTRAINT IF EXISTS ck_tp_tool_keywords_array;

ALTER TABLE tp_tool
    ADD CONSTRAINT ck_tp_tool_keywords_array CHECK (jsonb_typeof(keywords) = 'array');

COMMENT ON COLUMN tp_tool.keywords IS
    'free-form retrieval keywords, JSON array of strings (lowercase terms recommended); '
    'searched by the conversational tool catalog next to name and description; '
    'at most 20 terms of 64 characters each, empty array when unset';
