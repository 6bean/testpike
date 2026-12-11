-- Align the seeded capability rows with the route patterns the core controllers declare.
-- Path variable names are part of the endpoint key the registration DSL checks, so a row
-- naming a placeholder differently from the controller would never resolve at run time.
-- Guarded by IS DISTINCT FROM so replaying on an already-corrected database writes nothing.
UPDATE tp_mcp_capability SET path = '/internal/executors/cases/{caseId}/history' WHERE capability_key = 'get_exec_result' AND path IS DISTINCT FROM '/internal/executors/cases/{caseId}/history';
UPDATE tp_mcp_capability SET path = '/internal/documents/{id}/extraction' WHERE capability_key = 'doc_task.poll' AND path IS DISTINCT FROM '/internal/documents/{id}/extraction';
UPDATE tp_mcp_capability SET path = '/internal/documents/{id}/extraction-cancel' WHERE capability_key = 'doc_task.cancel' AND path IS DISTINCT FROM '/internal/documents/{id}/extraction-cancel';
UPDATE tp_mcp_capability SET path = '/internal/batches/{id}' WHERE capability_key = 'exec.status' AND path IS DISTINCT FROM '/internal/batches/{id}';
UPDATE tp_mcp_capability SET path = '/internal/batches/{id}/cancel' WHERE capability_key = 'exec.cancel' AND path IS DISTINCT FROM '/internal/batches/{id}/cancel';
UPDATE tp_mcp_capability SET path = '/internal/batches/{id}/report' WHERE capability_key = 'report.fetch' AND path IS DISTINCT FROM '/internal/batches/{id}/report';
