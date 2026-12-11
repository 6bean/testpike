-- Execution and report-center tool family: drive batches already created (start, pause,
-- resume, rerun of failed cases), observe batch progress (list, process runs, verdict,
-- case roster), and work the report center (generate, list, detail, program overview)
-- plus the asynchronous export pipeline (submit, poll, download).
--
-- The registry owns scope, confirmation obligations and the page anchor; endpoint, request
-- shape and write class live on the tool row (single-source shape from the capability
-- foundation). Read rows ride mcp.read; lifecycle writes ride mcp.exec because the object
-- they mutate is the execution or the report record, not the case body.
--
-- Existing coverage is not re-declared here: exec.run, exec.status, exec.cancel and
-- report.fetch already serve the batch create/status/cancel/report path from the earlier
-- seed, so this family only adds the routes those four do not reach.
--
-- Replay safety: tool inserts skip names that already exist, capability rows skip keys
-- that already exist.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'exec.start', 2, 'mcp-capability',
     'Start a prepared batch; optionally pass environment overrides and changed case refs so the run picks the right environment and refreshed script versions.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Batch id"},"env_overrides":{"type":"object","description":"Environment overrides for this run (optional)"},"changed_refs":{"type":"array","items":{"type":"object"},"description":"Case references refreshed before the run (optional)"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/batches/{id}/start'), 3, 1, 0),
    (NULL, 'exec.pause', 2, 'mcp-capability',
     'Pause a running batch after the cases already dispatched finish; a stale version is refused with a conflict.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Batch id"},"version":{"type":"integer","description":"Version read from exec.list or exec.status (optional)"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/batches/{id}/pause'), 3, 1, 0),
    (NULL, 'exec.resume', 2, 'mcp-capability',
     'Resume a paused batch from the point it stopped; a stale version is refused with a conflict.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Batch id"},"version":{"type":"integer","description":"Version read from exec.list or exec.status (optional)"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/batches/{id}/resume'), 3, 1, 0),
    (NULL, 'exec.rerun_failed', 2, 'mcp-capability',
     'Queue another pass over only the failed cases of a finished batch and report how many were requeued.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Batch id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/batches/{id}/rerun-failed'), 3, 1, 0),
    (NULL, 'exec.list', 2, 'mcp-capability',
     'List the batches of a project with status, keyword, paging and whitelisted sorting; temporary batches stay out of the default view.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"status":{"type":"integer","description":"Status filter (optional)"},"keyword":{"type":"string","description":"Name filter (optional)"},"page":{"type":"integer","description":"Page number (optional)"},"size":{"type":"integer","description":"Page size (optional)"},"sort_by":{"type":"string","description":"Sort column (optional)"},"sort_dir":{"type":"string","description":"Sort direction (optional)"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/batches'), 3, 1, 0),
    (NULL, 'exec.process_runs', 2, 'mcp-capability',
     'Read the recent execution-run rows of one batch (the sliding tail window the execution page follows), newest first.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Batch id"},"limit":{"type":"integer","description":"How many recent runs to return (optional)"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/batches/{id}/process-runs'), 3, 1, 0),
    (NULL, 'exec.verdict', 2, 'mcp-capability',
     'Read the pass/fail verdict of one batch: totals, pass rate and the gate result the CI channel consumes.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Batch id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/batches/{id}/verdict'), 3, 1, 0),
    (NULL, 'exec.cases', 2, 'mcp-capability',
     'List the cases inside one batch with their per-case execution outcome.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Batch id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/batches/{id}/cases'), 3, 1, 0),
    (NULL, 'report.center_generate', 2, 'mcp-capability',
     'Generate one report into the report center for a scope (project or program) and a period, then read it back with report.center_get.',
     '{"type":"object","properties":{"report_type":{"type":"integer","description":"Report type code"},"scope_type":{"type":"integer","description":"Scope kind (project or program)"},"scope_id":{"type":"integer","description":"Project or program id the report covers"},"period_start":{"type":"string","description":"Period start as an ISO date-time (optional)"},"period_end":{"type":"string","description":"Period end as an ISO date-time (optional)"}},"required":["report_type","scope_type","scope_id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/report-center/generate'), 3, 1, 0),
    (NULL, 'report.center_list', 2, 'mcp-capability',
     'List the report center entries with type, scope, period filters, paging and sorting.',
     '{"type":"object","properties":{"page":{"type":"integer","description":"Page number (optional)"},"size":{"type":"integer","description":"Page size (optional)"},"report_type":{"type":"integer","description":"Report type filter (optional)"},"scope_type":{"type":"integer","description":"Scope kind filter (optional)"},"scope_id":{"type":"integer","description":"Scope id filter (optional)"},"period_from":{"type":"string","description":"Period start filter (optional)"},"period_to":{"type":"string","description":"Period end filter (optional)"},"sort_by":{"type":"string","description":"Sort column (optional)"},"sort_dir":{"type":"string","description":"Sort direction (optional)"}},"required":[]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/report-center'), 3, 1, 0),
    (NULL, 'report.center_get', 2, 'mcp-capability',
     'Read one report-center entry with its full body and coverage numbers.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Report id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/report-center/{id}'), 3, 1, 0),
    (NULL, 'report.program_overview', 2, 'mcp-capability',
     'Read the program-lens dashboard: per-project live pass rates inside a period window (default last 7 days).',
     '{"type":"object","properties":{"program_id":{"type":"integer","description":"Program id"},"from":{"type":"string","description":"Window start as an ISO date-time (optional)"},"to":{"type":"string","description":"Window end as an ISO date-time (optional)"}},"required":["program_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/report-center/program-overview'), 3, 1, 0),
    (NULL, 'report.export', 2, 'mcp-capability',
     'Submit an asynchronous report export (optionally masked) and receive the export task that report.export_status tracks.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"},"report_type":{"type":"string","description":"Report type to export (optional)"},"masked":{"type":"boolean","description":"Export the masked variant (optional)"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/reports/export'), 3, 1, 0),
    (NULL, 'report.export_status', 2, 'mcp-capability',
     'List the export tasks of a project with their progress and finish state.',
     '{"type":"object","properties":{"project_id":{"type":"integer","description":"Project id"}},"required":["project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/reports/export-tasks'), 3, 1, 0),
    (NULL, 'report.export_download', 2, 'mcp-capability',
     'Fetch the produced file of a finished export task.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Export task id"},"project_id":{"type":"integer","description":"Project id"}},"required":["id","project_id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/reports/export-tasks/{id}/download'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('exec.start',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'exec.start'),
     'mcp.exec', 'executions', 'none', true, '/batches',
     '启动执行批次', 'Start a prepared batch', 'active', 2590, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('exec.pause',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'exec.pause'),
     'mcp.exec', 'executions', 'none', true, '/batches',
     '暂停执行批次', 'Pause a running batch', 'active', 2600, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('exec.resume',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'exec.resume'),
     'mcp.exec', 'executions', 'none', true, '/batches',
     '恢复已暂停批次', 'Resume a paused batch', 'active', 2610, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('exec.rerun_failed',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'exec.rerun_failed'),
     'mcp.exec', 'executions', 'none', true, '/batches',
     '重跑失败用例', 'Rerun the failed cases', 'active', 2620, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('exec.list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'exec.list'),
     'mcp.read', 'executions', 'none', false, '/batches',
     '查看批次列表', 'List execution batches', 'active', 2630, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('exec.process_runs',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'exec.process_runs'),
     'mcp.read', 'executions', 'none', false, '/execution',
     '查看批次进程动态', 'Read the batch run window', 'active', 2640, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('exec.verdict',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'exec.verdict'),
     'mcp.read', 'executions', 'none', false, '/batches',
     '查看批次结论', 'Read the batch verdict', 'active', 2650, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('exec.cases',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'exec.cases'),
     'mcp.read', 'executions', 'none', false, '/batches',
     '查看批次用例结果', 'List the cases of a batch', 'active', 2660, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('report.center_generate',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'report.center_generate'),
     'mcp.exec', 'reports', 'none', true, '/report',
     '生成报告', 'Generate a report', 'active', 2670, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('report.center_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'report.center_list'),
     'mcp.read', 'reports', 'none', false, '/report',
     '查看报告清单', 'List report-center entries', 'active', 2680, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('report.center_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'report.center_get'),
     'mcp.read', 'reports', 'none', false, '/report',
     '查看报告详情', 'Read one report', 'active', 2690, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('report.program_overview',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'report.program_overview'),
     'mcp.read', 'reports', 'none', false, '/report',
     '查看项目群总览', 'Read the program overview', 'active', 2700, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('report.export',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'report.export'),
     'mcp.exec', 'reports', 'none', true, '/report',
     '提交报告导出', 'Submit a report export', 'active', 2710, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('report.export_status',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'report.export_status'),
     'mcp.read', 'reports', 'none', false, '/report',
     '查看导出任务进度', 'Track export tasks', 'active', 2720, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('report.export_download',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'report.export_download'),
     'mcp.read', 'reports', 'none', false, '/report',
     '下载导出文件', 'Download a finished export', 'active', 2730, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
