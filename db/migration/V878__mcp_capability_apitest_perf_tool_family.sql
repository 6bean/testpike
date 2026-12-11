-- API-testing and performance tool family: work the interface desk (collection and request
-- roster, immediate single-request runs, exchange detail, offline assertion re-judge, one-shot
-- dependency-closure runs), read the inventory and contract doors, and observe the performance
-- workbench (scenarios, run ledger, run detail, report, gate approvals) plus the two lifecycle
-- writes (save a scenario, launch a run).
--
-- The registry owns scope, confirmation obligations and the page anchor; endpoint, request
-- shape and write class live on the tool row (single-source shape from the capability
-- foundation). Read rows ride mcp.read; lifecycle writes ride mcp.exec because the object
-- they mutate is the run or the scenario record, not the case body.
--
-- Deliberately NOT registered here (design section seven): the load-gate approve/reject pair
-- stays a human production-change door, /runs/stop-all is a mass-kill surface, and the POST
-- pre-check helper is a UI-only validation call.
--
-- Replay safety: tool inserts skip names that already exist, capability rows skip keys
-- that already exist.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'api.collections_list', 2, 'mcp-capability',
     'List the API collections of one project (or a program lens when programId is above zero) in the order the operator maintains.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"programId":{"type":"integer","description":"Program lens id (optional, 0 = project lens)"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/apitest/collections'), 3, 1, 0),
    (NULL, 'api.requests_list', 2, 'mcp-capability',
     'List the requests inside one collection in the user-maintained order.',
     '{"type":"object","properties":{"collectionId":{"type":"integer","description":"Collection id"}},"required":["collectionId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/apitest/requests'), 3, 1, 0),
    (NULL, 'api.run_get', 2, 'mcp-capability',
     'Read one API test run row: state, verdict and timing while the run finishes.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Run id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/apitest/runs/{id}'), 3, 1, 0),
    (NULL, 'api.run_exchange', 2, 'mcp-capability',
     'Read the full request/response/assertion exchange of one finished run (refused with guidance when no snapshot exists).',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Run id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/apitest/runs/{id}/exchange'), 3, 1, 0),
    (NULL, 'api.runset_get', 2, 'mcp-capability',
     'Read one run-set detail row: the batch of runs it groups and their aggregate state.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Run-set id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/apitest/run-sets/{id}'), 3, 1, 0),
    (NULL, 'api.request_save', 2, 'mcp-capability',
     'Create an API request definition inside a collection (method, path, headers, body, auth, assertions); absolute URLs and invalid assertion groups are refused at save time.',
     '{"type":"object","properties":{"collectionId":{"type":"integer","description":"Owning collection id"},"name":{"type":"string","description":"Request name"},"method":{"type":"string","description":"HTTP method"},"urlPath":{"type":"string","description":"Path (no absolute URL)"},"headersJson":{"type":"string","description":"Header map as JSON text (optional)"},"bodyText":{"type":"string","description":"Request body (optional)"},"authJson":{"type":"string","description":"Auth material override as JSON text (optional)"},"assertionsJson":{"type":"string","description":"Assertion groups as JSON text (optional)"},"preconditionJson":{"type":"string","description":"Precondition as JSON text (optional)"},"loopJson":{"type":"string","description":"Loop policy as JSON text (optional)"},"protocol":{"type":"string","description":"Transport protocol (optional)"}},"required":["collectionId","name","method","urlPath"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/apitest/requests'), 3, 1, 0),
    (NULL, 'api.run_now', 2, 'mcp-capability',
     'Queue an immediate test of one saved API request against an optional environment choice; returns the run row the status and exchange doors read back.',
     '{"type":"object","properties":{"requestId":{"type":"integer","description":"Request definition id"},"envId":{"type":"integer","description":"Environment id (optional)"}},"required":["requestId"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/apitest/runs'), 3, 1, 0),
    (NULL, 'api.run_rejudge', 2, 'mcp-capability',
     'Recompute the verdict of one finished run offline from its recorded exchange using the current (or supplied) assertion rules; nothing is re-dispatched.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Run id"},"assertionsJson":{"type":"string","description":"Assertion groups as JSON text (optional; empty reuses the stored rules)"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/apitest/runs/{id}/rejudge'), 3, 1, 0),
    (NULL, 'api.runset_closure_run', 2, 'mcp-capability',
     'One-click run of the whole dependency closure of a collection (or from one request onward) as a single run-set; returns the run-set api.runset_get tracks.',
     '{"type":"object","properties":{"collectionId":{"type":"integer","description":"Collection id"},"envId":{"type":"integer","description":"Environment id (optional)"},"name":{"type":"string","description":"Run-set name (optional)"},"interruptionMode":{"type":"string","description":"Stop-on-failure policy (optional)"},"requestId":{"type":"integer","description":"Start only from this request (optional)"}},"required":["collectionId"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/apitest/run-sets/closure-runs'), 3, 1, 0),
    (NULL, 'api.inventory_endpoints', 2, 'mcp-capability',
     'Page through the endpoint rows of one imported contract (optionally only the ones no case covers yet).',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"specName":{"type":"string","description":"Contract name as listed by the spec door"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"pageSize":{"type":"integer","description":"Page size (optional, default 20)"},"uncoveredOnly":{"type":"boolean","description":"Only endpoints without case coverage (optional)"}},"required":["projectId","specName"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/api-inventory/endpoints'), 3, 1, 0),
    (NULL, 'api.spec_get', 2, 'mcp-capability',
     'Read one stored API contract with its meta (source, version, endpoint count).',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Contract id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/api-specs/{id}'), 3, 1, 0),
    (NULL, 'perf.scenarios_list', 2, 'mcp-capability',
     'List the performance scenarios of a project with their pressure model and schedule state.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/perf/scenarios'), 3, 1, 0),
    (NULL, 'perf.runs_list', 2, 'mcp-capability',
     'List the recent performance runs of one scenario, newest first, with optional keyword and golden-mark filters.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"scenarioId":{"type":"integer","description":"Scenario id"},"keyword":{"type":"string","description":"Name filter (optional)"},"limit":{"type":"integer","description":"How many rows to return (optional)"},"mark":{"type":"string","description":"Golden-mark filter (optional)"}},"required":["projectId","scenarioId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/perf/runs'), 3, 1, 0),
    (NULL, 'perf.run_get', 2, 'mcp-capability',
     'Read one performance run row: state, progress and the gate decision recorded for it.',
     '{"type":"object","properties":{"runId":{"type":"integer","description":"Run id"},"projectId":{"type":"integer","description":"Project id"}},"required":["runId","projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/perf/runs/{runId}'), 3, 1, 0),
    (NULL, 'perf.run_report', 2, 'mcp-capability',
     'Build the report of one finished performance run: percentiles, throughput, error rate and the SLA verdict (single computation source as the page).',
     '{"type":"object","properties":{"runId":{"type":"integer","description":"Run id"},"projectId":{"type":"integer","description":"Project id"}},"required":["runId","projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/perf/runs/{runId}/report'), 3, 1, 0),
    (NULL, 'perf.gate_state', 2, 'mcp-capability',
     'Read the pending and historical load-gate approvals of a project (observation only: the approve/reject decision stays a human door).',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/perf/approvals'), 3, 1, 0),
    (NULL, 'perf.scenario_save', 2, 'mcp-capability',
     'Create a performance scenario: pressure model and configuration, login strategy, steps, SLA targets, isolation and dataset wiring.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id (query parameter)"},"name":{"type":"string","description":"Scenario name"},"envId":{"type":"integer","description":"Environment id (optional)"},"pressureModel":{"type":"string","description":"Pressure model code (optional)"},"pressureConfig":{"type":"object","description":"Pressure knobs as a number map (optional)"},"loginStrategy":{"type":"string","description":"Login strategy code (optional)"},"steps":{"type":"array","items":{"type":"object"},"description":"Step roster (optional)"},"slaJson":{"type":"object","description":"SLA targets as a number map (optional)"},"isolationMode":{"type":"string","description":"Isolation mode (optional)"},"datasetId":{"type":"integer","description":"Dataset id (optional)"},"engine":{"type":"string","description":"Driver engine (optional)"}},"required":["projectId","name"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/perf/scenarios'), 3, 1, 0),
    (NULL, 'perf.run_start', 2, 'mcp-capability',
     'Launch a performance run of one scenario; the load gate decides whether it starts directly or waits for a human approval, and perf.run_get tracks the outcome.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Scenario id"},"projectId":{"type":"integer","description":"Project id"},"envId":{"type":"integer","description":"Environment id (optional)"}},"required":["id","projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/perf/scenarios/{id}/runs'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('api.collections_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.collections_list'),
     'mcp.read', 'apitest', 'none', false, '/api-test',
     '查看接口集合清单', 'List API collections', 'active', 2740, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.requests_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.requests_list'),
     'mcp.read', 'apitest', 'none', false, '/api-test',
     '查看集合内接口', 'List the requests of a collection', 'active', 2750, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.run_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.run_get'),
     'mcp.read', 'apitest', 'none', false, '/api-test',
     '查看接口运行状态', 'Read one API run', 'active', 2760, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.run_exchange',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.run_exchange'),
     'mcp.read', 'apitest', 'none', false, '/api-test',
     '查看运行交换明细', 'Read the run exchange detail', 'active', 2770, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.runset_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.runset_get'),
     'mcp.read', 'apitest', 'none', false, '/api-test',
     '查看运行集进度', 'Read a run-set', 'active', 2780, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.request_save',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.request_save'),
     'mcp.exec', 'apitest', 'none', true, '/api-test',
     '保存接口定义', 'Create an API request', 'active', 2790, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.run_now',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.run_now'),
     'mcp.exec', 'apitest', 'none', true, '/api-test',
     '立即测试单接口', 'Run one API request now', 'active', 2800, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.run_rejudge',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.run_rejudge'),
     'mcp.exec', 'apitest', 'none', true, '/api-test',
     '断言离线复算', 'Rejudge a run offline', 'active', 2810, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.runset_closure_run',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.runset_closure_run'),
     'mcp.exec', 'apitest', 'none', true, '/api-test',
     '依赖闭包一键跑', 'Run the dependency closure', 'active', 2820, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.inventory_endpoints',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.inventory_endpoints'),
     'mcp.read', 'spec', 'none', false, '/api-inventory',
     '查看接口清单端点', 'List inventory endpoints', 'active', 2830, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('api.spec_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'api.spec_get'),
     'mcp.read', 'spec', 'none', false, '/api-inventory',
     '查看接口契约详情', 'Read one API contract', 'active', 2840, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('perf.scenarios_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'perf.scenarios_list'),
     'mcp.read', 'perf', 'none', false, '/perf',
     '查看压测场景清单', 'List performance scenarios', 'active', 2850, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('perf.runs_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'perf.runs_list'),
     'mcp.read', 'perf', 'none', false, '/perf',
     '查看压测运行历史', 'List performance runs', 'active', 2860, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('perf.run_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'perf.run_get'),
     'mcp.read', 'perf', 'none', false, '/perf',
     '查看压测运行详情', 'Read one performance run', 'active', 2870, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('perf.run_report',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'perf.run_report'),
     'mcp.read', 'perf', 'none', false, '/perf',
     '读取压测运行报告', 'Build the performance report', 'active', 2880, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('perf.gate_state',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'perf.gate_state'),
     'mcp.read', 'perf', 'none', false, '/perf',
     '查看压测门状态', 'Read the load-gate approvals', 'active', 2890, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('perf.scenario_save',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'perf.scenario_save'),
     'mcp.exec', 'perf', 'none', true, '/perf',
     '保存压测场景', 'Create a performance scenario', 'active', 2900, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('perf.run_start',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'perf.run_start'),
     'mcp.exec', 'perf', 'none', true, '/perf',
     '启动压测运行', 'Launch a performance run', 'active', 2910, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
