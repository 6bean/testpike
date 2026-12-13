-- App-automation, script, mock and data-factory tool family: manage the device roster and the
-- element library behind page mapping, read a case script with its version ledger and flowchart,
-- work the stub side of an existing mock space (the four space/hit/stub-create/publish doors stay
-- registered by their own earlier seed), and observe plus trigger the data-factory templates.
--
-- The registry owns scope, confirmation obligations and the page anchor; endpoint, request shape
-- and write class live on the tool row (single-source shape from the capability foundation).
-- Read rows ride mcp.read; device lifecycle writes ride mcp.exec (they mutate the execution
-- substrate), element writes ride mcp.script (the element library is script asset material), stub
-- edits ride mcp.mock (same scope the stub create door already carries) and factory runs ride
-- mcp.exec (the object mutated is the run ledger, same posture as a performance run start).
--
-- Deliberately NOT registered here: device delete and element delete are destructive substrate
-- doors the page keeps behind a human confirm; the lease acquire/release/renew trio is the
-- executor-side protocol surface (executor identity required, not an agent action); the traffic
-- snapshot door serves the mock-server loader and must stay machine-only; space create,
-- transition, hit listing and stub create stay on their existing seed rows (one door, one row).
--
-- Replay safety: tool inserts skip names that already exist, capability rows skip keys
-- that already exist.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'appauto.devices_list', 2, 'mcp-capability',
     'List the managed app-automation devices of one project, optionally narrowed to a label.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"label":{"type":"string","description":"Label filter (optional)"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/appauto/devices'), 3, 1, 0),
    (NULL, 'appauto.device_get', 2, 'mcp-capability',
     'Read one device row: connection material, state and quarantine flag.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Device id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/appauto/devices/{id}'), 3, 1, 0),
    (NULL, 'appauto.device_register', 2, 'mcp-capability',
     'Register a managed device (name, serial, transport address, model, screen metrics, labels) so leases can target it.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Owning project id (optional)"},"name":{"type":"string","description":"Device display name"},"serial":{"type":"string","description":"Device serial number"},"deviceType":{"type":"string","description":"Device type code (optional)"},"adbAddress":{"type":"string","description":"ADB transport address (optional)"},"model":{"type":"string","description":"Model name (optional)"},"osVersion":{"type":"string","description":"OS version (optional)"},"resolution":{"type":"string","description":"Screen resolution (optional)"},"dpi":{"type":"integer","description":"Screen density (optional)"},"labels":{"type":"array","items":{"type":"string"},"description":"Free-form labels (optional)"},"platform":{"type":"string","description":"OS platform (optional)"}},"required":["name","serial"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/appauto/devices'), 3, 1, 0),
    (NULL, 'appauto.device_unquarantine', 2, 'mcp-capability',
     'Release one quarantined device back into the schedulable pool after its health verdict window has passed.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Device id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/appauto/devices/{id}/unquarantine'), 3, 1, 0),
    (NULL, 'appauto.elements_page', 2, 'mcp-capability',
     'Page through the element library of one project with optional keyword and locator-type filters, newest first.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"keyword":{"type":"string","description":"Name filter (optional)"},"locatorType":{"type":"string","description":"Locator type filter (optional)"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"pageSize":{"type":"integer","description":"Page size (optional, default 20)"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/appauto/elements'), 3, 1, 0),
    (NULL, 'appauto.element_get', 2, 'mcp-capability',
     'Read one element profile: locator configuration, scaled variants and confidence threshold.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Element id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/appauto/elements/{id}'), 3, 1, 0),
    (NULL, 'appauto.element_save', 2, 'mcp-capability',
     'Create an element profile in the library (name, locator type and configuration, variants, confidence threshold); duplicate names in the project are refused at save time.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Owning project id (query parameter)"},"name":{"type":"string","description":"Element name"},"locatorType":{"type":"string","description":"Locator type code"},"locatorConfig":{"type":"object","description":"Locator knobs as a key-value map (optional)"},"variants":{"type":"array","items":{"type":"object"},"description":"Scaled variants (optional)"},"confidenceThreshold":{"type":"number","description":"Match confidence threshold (optional)"}},"required":["projectId","name","locatorType"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/appauto/elements'), 3, 1, 0),
    (NULL, 'appauto.element_capture', 2, 'mcp-capability',
     'Collaborative capture: crop one region out of a buffered live frame of a running task and file it as an image element profile with scaled variants; returns the new element id.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Owning project id (query parameter)"},"taskId":{"type":"integer","description":"Live task whose frame buffer feeds the crop"},"frameIndex":{"type":"integer","description":"Frame index inside the buffer (optional, newest when omitted)"},"name":{"type":"string","description":"Element name"},"x":{"type":"integer","description":"Crop left edge in frame pixels"},"y":{"type":"integer","description":"Crop top edge in frame pixels"},"width":{"type":"integer","description":"Crop width in frame pixels"},"height":{"type":"integer","description":"Crop height in frame pixels"},"scales":{"type":"array","items":{"type":"number"},"description":"Variant scales (optional)"},"confidenceThreshold":{"type":"number","description":"Match confidence threshold (optional)"}},"required":["projectId","taskId","name","x","y","width","height"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/appauto/elements/capture'), 3, 1, 0),
    (NULL, 'script.get', 2, 'mcp-capability',
     'Read the current automation script of one case: schema version and action body.',
     '{"type":"object","properties":{"caseId":{"type":"integer","description":"Case id"}},"required":["caseId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/scripts/{caseId}'), 3, 1, 0),
    (NULL, 'script.versions', 2, 'mcp-capability',
     'List the version history of one case script, newest first, with author and reason per row.',
     '{"type":"object","properties":{"caseId":{"type":"integer","description":"Case id"}},"required":["caseId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/scripts/{caseId}/versions'), 3, 1, 0),
    (NULL, 'script.version_diff', 2, 'mcp-capability',
     'Diff one script version against its predecessor (or a pinned base version): added, removed and changed actions.',
     '{"type":"object","properties":{"caseId":{"type":"integer","description":"Case id"},"v":{"type":"integer","description":"Version to inspect"},"baseVersion":{"type":"integer","description":"Base version to compare against (optional)"}},"required":["caseId","v"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/scripts/{caseId}/versions/{v}/diff'), 3, 1, 0),
    (NULL, 'script.flowchart', 2, 'mcp-capability',
     'Render the persisted script of one case as a flowchart graph (same computation source as the page canvas).',
     '{"type":"object","properties":{"caseId":{"type":"integer","description":"Case id"}},"required":["caseId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/scripts/{caseId}/flowchart'), 3, 1, 0),
    (NULL, 'mock.stub_page', 2, 'mcp-capability',
     'One paged window of the rules of a mock space in evaluation order (the display-scale door; the full list stays for the traffic loader).',
     '{"type":"object","properties":{"spaceId":{"type":"integer","description":"Mock space id"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"pageSize":{"type":"integer","description":"Page size (optional, default 20)"}},"required":["spaceId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/mock/stub/page'), 3, 1, 0),
    (NULL, 'mock.space_get', 2, 'mcp-capability',
     'Read one mock space by id: routing handle, lifecycle state and miss policy (the reverse lookup that resolves a space to its project).',
     '{"type":"object","properties":{"spaceId":{"type":"integer","description":"Mock space id"}},"required":["spaceId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/mock/space/get'), 3, 1, 0),
    (NULL, 'mock.stub_update', 2, 'mcp-capability',
     'Edit one stub rule in place (same save-chain gates as create: match shape, response material, optimistic version echo); ordering and provenance immutability stay server-side.',
     '{"type":"object","properties":{"stubId":{"type":"integer","description":"Stub rule id (query parameter)"},"name":{"type":"string","description":"Rule name (optional)"},"priority":{"type":"integer","description":"Evaluation priority (optional)"},"method":{"type":"string","description":"HTTP method (optional)"},"pathMatchType":{"type":"string","description":"Path match mode (optional)"},"pathPattern":{"type":"string","description":"Path pattern (optional)"},"matchersJson":{"type":"string","description":"Extra matchers as JSON text (optional)"},"responseJson":{"type":"string","description":"Served response as JSON text (optional)"},"scenarioName":{"type":"string","description":"Bound scenario name (optional)"},"requiredState":{"type":"string","description":"Scenario state the rule answers in (optional)"},"newState":{"type":"string","description":"Scenario state the rule advances to (optional)"},"enabled":{"type":"boolean","description":"Serving switch (optional)"},"expectedVersion":{"type":"integer","description":"Optimistic lock version (optional)"}},"required":["stubId"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/mock/stub/update'), 3, 1, 0),
    (NULL, 'mock.stub_delete', 2, 'mcp-capability',
     'Remove one stub rule; the traffic plane stops serving it on its next poll.',
     '{"type":"object","properties":{"stubId":{"type":"integer","description":"Stub rule id"}},"required":["stubId"]}'::jsonb,
     1, jsonb_build_object('method', 'DELETE', 'url', '/internal/mock/stub/delete'), 3, 1, 0),
    (NULL, 'datafactory.list', 2, 'mcp-capability',
     'Page through the data-factory templates of one project with keyword and type filters.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"keyword":{"type":"string","description":"Name filter (optional)"},"type":{"type":"integer","description":"Template type filter (optional)"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 20)"},"sortBy":{"type":"string","description":"Sort column (optional)"},"sortDir":{"type":"string","description":"Sort direction (optional)"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/data-factories'), 3, 1, 0),
    (NULL, 'datafactory.run', 2, 'mcp-capability',
     'Execute one data-factory template now: the generation plan fills the project pool and the result row counts what landed.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Template id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/data-factories/{id}/run'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('appauto.devices_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'appauto.devices_list'),
     'mcp.read', 'appauto', 'none', false, '/appauto/devices',
     '查看设备清单', 'List automation devices', 'active', 2920, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('appauto.device_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'appauto.device_get'),
     'mcp.read', 'appauto', 'none', false, '/appauto/devices',
     '查看设备详情', 'Read one device', 'active', 2930, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('appauto.device_register',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'appauto.device_register'),
     'mcp.exec', 'appauto', 'none', true, '/appauto/devices',
     '登记自动化设备', 'Register a device', 'active', 2940, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('appauto.device_unquarantine',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'appauto.device_unquarantine'),
     'mcp.exec', 'appauto', 'none', true, '/appauto/devices',
     '解除设备隔离', 'Release a quarantined device', 'active', 2950, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('appauto.elements_page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'appauto.elements_page'),
     'mcp.read', 'appauto', 'none', false, '/appauto/elements',
     '查看页面元素清单', 'Page the element library', 'active', 2960, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('appauto.element_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'appauto.element_get'),
     'mcp.read', 'appauto', 'none', false, '/appauto/elements',
     '查看元素档案', 'Read one element profile', 'active', 2970, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('appauto.element_save',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'appauto.element_save'),
     'mcp.script', 'appauto', 'none', true, '/appauto/elements',
     '保存页面元素', 'Create an element profile', 'active', 2980, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('appauto.element_capture',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'appauto.element_capture'),
     'mcp.script', 'appauto', 'none', true, '/appauto/elements',
     '截帧登记元素', 'Capture an element from a live frame', 'active', 2990, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('script.get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'script.get'),
     'mcp.read', 'scripts', 'none', false, '/cases',
     '查看用例脚本', 'Read the case script', 'active', 3000, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('script.versions',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'script.versions'),
     'mcp.read', 'scripts', 'none', false, '/cases',
     '查看脚本版本史', 'List script versions', 'active', 3010, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('script.version_diff',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'script.version_diff'),
     'mcp.read', 'scripts', 'none', false, '/cases',
     '比对脚本版本差异', 'Diff one script version', 'active', 3020, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('script.flowchart',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'script.flowchart'),
     'mcp.read', 'scripts', 'none', false, '/cases',
     '查看脚本流程图', 'Render the script flowchart', 'active', 3030, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('mock.stub_page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'mock.stub_page'),
     'mcp.read', 'mock', 'none', false, '/mock/spaces',
     '查看空间桩规则', 'Page the stub rules of a space', 'active', 3040, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('mock.space_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'mock.space_get'),
     'mcp.read', 'mock', 'none', false, '/mock/spaces',
     '查看 Mock 空间详情', 'Read one mock space', 'active', 3050, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('mock.stub_update',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'mock.stub_update'),
     'mcp.mock', 'mock', 'none', true, '/mock/spaces',
     '修改桩规则', 'Edit one stub rule', 'active', 3060, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('mock.stub_delete',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'mock.stub_delete'),
     'mcp.mock', 'mock', 'none', true, '/mock/spaces',
     '删除桩规则', 'Remove one stub rule', 'active', 3070, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('datafactory.list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'datafactory.list'),
     'mcp.read', 'datafactory', 'none', false, '/data-factories',
     '查看数据工厂模板', 'List data-factory templates', 'active', 3080, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('datafactory.run',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'datafactory.run'),
     'mcp.exec', 'datafactory', 'none', true, '/data-factories',
     '执行数据工厂模板', 'Run a data-factory template', 'active', 3090, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
