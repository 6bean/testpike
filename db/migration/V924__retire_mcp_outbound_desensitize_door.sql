-- R87-C: retire the MCP outbound scrubbing downgrade switch.
-- With the door off, tool-call bodies leaving the platform toward external
-- MCP servers were allowed to carry raw credentials and PII — the off shape
-- served no legible user scenario, so scrubbing is now unconditional inside
-- McpOutboundDesensitizeGate and no production source references this key
-- (the never-read probe in tools/mcp_outbound_coverage_gate.py pins that).
-- Flyway is not wired in this project: apply manually (DBA path), then
-- regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.
DELETE FROM tp_sys_config WHERE config_key='ai.mcp.outbound-desensitize-enforce';
