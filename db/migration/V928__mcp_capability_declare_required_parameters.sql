-- MCP capability runtime definitions must declare their parameter map AND the
-- required set, even when the bound endpoint takes no arguments: a client that
-- cannot tell "this door takes nothing" from "this door forgot to say what it
-- takes" has no honest way to build the call. The tool seed rows for the
-- no-argument read doors carried only {"type":"object","properties":{}} (for
-- example ai.batch_limit, judge.evalsets, scheduler.health), so the runtime
-- definition view advertised a schema with no required list at all.
--
-- The fill is deliberately narrow: only tool rows bound to an active capability
-- are touched, only the missing "required" key is added ([] = "nothing
-- required"), and a row that already declares the key keeps its exact bytes.
-- Every replay is therefore zero-write, and an operator-authored tool row that
-- lives outside the capability registry is left alone.
UPDATE tp_tool t
SET input_schema = jsonb_set(t.input_schema, '{required}', '[]'::jsonb)
WHERE jsonb_typeof(t.input_schema) = 'object'
  AND jsonb_typeof(t.input_schema -> 'required') IS DISTINCT FROM 'array'
  AND EXISTS (
      SELECT 1 FROM tp_mcp_capability c
      WHERE c.tool_id = t.id
        AND c.status = 'active'
  );
