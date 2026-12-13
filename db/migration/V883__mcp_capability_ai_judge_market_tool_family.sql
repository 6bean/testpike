-- AI generation-task, evaluation and marketplace tool family: observe adaptive generation tasks
-- and batch progress, read the judge run ledger with its scorecards, diffs and eval-set catalog,
-- and page the skill, tool and plugin marketplace listings.
--
-- The registry owns scope, confirmation obligations and the page anchor; endpoint, request shape
-- and write class live on the tool row (single-source shape from the capability foundation).
-- Read rows ride mcp.read; the batch cost estimate rides mcp.gen because it answers the same
-- question the generation submit door asks (lines x scenarios x rounds pricing) and shares its
-- budget vocabulary.
--
-- Deliberately NOT registered here: generation submits and the task answer/park/resume/cancel
-- controls mutate the generation ledger and stay page-driven with their cost-gate dialogs; the
-- eval-set raise/publish trio and run dispatch feed the release gate ledger, so publishing-style
-- moves keep the human confirm the task explicitly froze; marketplace write doors (skill/tool
-- create, update, delete, submit/approve/reject/retire, plugin register and enable) are asset
-- lifecycle actions the pages own; the artifact grant door hands out download material and must
-- stay machine-only.
--
-- Replay safety: tool inserts skip names that already exist, capability rows skip keys
-- that already exist.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'ai.task_get', 2, 'mcp-capability',
     'Read one generation task: state, model, scenario plan and result counters.',
     '{"type":"object","properties":{"taskId":{"type":"integer","description":"Generation task id"}},"required":["taskId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/ai-tasks/{taskId}'), 3, 1, 0),
    (NULL, 'ai.task_events', 2, 'mcp-capability',
     'Read the process-event tail of one generation task from a cursor, so a running task can be followed without refreshing the page.',
     '{"type":"object","properties":{"taskId":{"type":"integer","description":"Generation task id"},"cursor":{"type":"integer","description":"Event cursor (optional, default 0)"},"limit":{"type":"integer","description":"Max events to return (optional)"}},"required":["taskId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/ai-tasks/{taskId}/process-events'), 3, 1, 0),
    (NULL, 'ai.task_latest_single', 2, 'mcp-capability',
     'Read the most recent single-requirement generation task of one project (the card the generate page shows first).',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/ai-tasks/latest-single'), 3, 1, 0),
    (NULL, 'ai.batch_get', 2, 'mcp-capability',
     'Read one batch generation run: item progress, totals and stage counters.',
     '{"type":"object","properties":{"batchId":{"type":"integer","description":"Batch run id"}},"required":["batchId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/ai-batches/{batchId}'), 3, 1, 0),
    (NULL, 'ai.batch_limit', 2, 'mcp-capability',
     'Read the current batch defaults: max rows per submit, auto-enumerate flag and enumeration window width.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/ai-batches/limit'), 3, 1, 0),
    (NULL, 'ai.batch_estimate', 2, 'mcp-capability',
     'Estimate the cost of a batch generation before submitting: lines x scenarios x rounds pricing against the budget gate. Computed only, nothing is persisted.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"requirements":{"type":"array","items":{"type":"string"},"description":"Requirement texts (legacy plain form)"},"items":{"type":"array","items":{"type":"object"},"description":"Structured batch items (optional, supersedes plain texts)"},"previewBatchId":{"type":"integer","description":"Preview batch id carrying the frozen multiplier (optional)"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'POST', 'url', '/internal/ai-batches/estimate'), 3, 1, 0),
    (NULL, 'judge.runs_page', 2, 'mcp-capability',
     'Page through evaluation runs, optionally narrowed by eval-set name and run status.',
     '{"type":"object","properties":{"evalsetName":{"type":"string","description":"Eval-set name filter (optional)"},"status":{"type":"integer","description":"Run status filter (optional)"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 20)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/judge/runs'), 3, 1, 0),
    (NULL, 'judge.run_get', 2, 'mcp-capability',
     'Read one evaluation run: target, frozen anchors and verdict counters.',
     '{"type":"object","properties":{"runId":{"type":"integer","description":"Evaluation run id"}},"required":["runId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/judge/runs/{runId}'), 3, 1, 0),
    (NULL, 'judge.scorecard', 2, 'mcp-capability',
     'Read the scorecard of one evaluation run: per-family rubric aggregates and the overall verdict.',
     '{"type":"object","properties":{"runId":{"type":"integer","description":"Evaluation run id"}},"required":["runId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/judge/runs/{runId}/scorecard'), 3, 1, 0),
    (NULL, 'judge.runs_diff', 2, 'mcp-capability',
     'Diff two evaluation runs sample by sample (improved / regressed / unchanged), paginated and sortable.',
     '{"type":"object","properties":{"a":{"type":"integer","description":"Left run id"},"b":{"type":"integer","description":"Right run id"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 50)"}},"required":["a","b"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/judge/runs/diff'), 3, 1, 0),
    (NULL, 'judge.evalsets', 2, 'mcp-capability',
     'List evaluation sets with their version ledger (sample counts and publish state per version).',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/judge/evalsets'), 3, 1, 0),
    (NULL, 'judge.evalset_samples', 2, 'mcp-capability',
     'Read the samples of one evaluation-set version: input material and expected output anchors.',
     '{"type":"object","properties":{"setName":{"type":"string","description":"Evaluation set name"},"version":{"type":"integer","description":"Set version number"}},"required":["setName","version"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/judge/evalset/samples'), 3, 1, 0),
    (NULL, 'judge.rubrics', 2, 'mcp-capability',
     'List the latest rubric of every rubric family used by the judge.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/judge/rubrics'), 3, 1, 0),
    (NULL, 'judge.review_queue', 2, 'mcp-capability',
     'Page the human-review queue of evaluation verdicts (samples the judge flagged for a second opinion).',
     '{"type":"object","properties":{"runId":{"type":"integer","description":"Restrict to one run (optional)"},"page":{"type":"integer","description":"Page offset counter (optional, default 0)"},"size":{"type":"integer","description":"Page size (optional, default 20)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/judge/review-queue'), 3, 1, 0),
    (NULL, 'skill.page', 2, 'mcp-capability',
     'Page through skill assets with keyword, type, status, project and tag filters, newest first.',
     '{"type":"object","properties":{"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 20)"},"keyword":{"type":"string","description":"Name filter (optional)"},"type":{"type":"integer","description":"Skill type filter (optional)"},"status":{"type":"integer","description":"Skill status filter (optional)"},"projectId":{"type":"integer","description":"Project filter (optional)"},"tagId":{"type":"integer","description":"Tag filter (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/skills'), 3, 1, 0),
    (NULL, 'skill.market_page', 2, 'mcp-capability',
     'Page the published skill marketplace across projects (install candidates with version and tag columns).',
     '{"type":"object","properties":{"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 20)"},"keyword":{"type":"string","description":"Name filter (optional)"},"type":{"type":"integer","description":"Skill type filter (optional)"},"tagId":{"type":"integer","description":"Tag filter (optional)"},"sortBy":{"type":"string","description":"Sort key (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/skills/market'), 3, 1, 0),
    (NULL, 'tool.page', 2, 'mcp-capability',
     'Page through tool assets with keyword, type, status, project and category filters, newest first.',
     '{"type":"object","properties":{"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 20)"},"keyword":{"type":"string","description":"Name filter (optional)"},"type":{"type":"integer","description":"Tool type filter (optional)"},"status":{"type":"integer","description":"Tool status filter (optional)"},"projectId":{"type":"integer","description":"Project filter (optional)"},"category":{"type":"string","description":"Category filter (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/tools'), 3, 1, 0),
    (NULL, 'plugin.list', 2, 'mcp-capability',
     'List installed plugins with their enable state, optionally narrowed by industry and enabled flag.',
     '{"type":"object","properties":{"industry":{"type":"string","description":"Industry filter (optional)"},"enabled":{"type":"boolean","description":"Enable-state filter (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/plugins'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('ai.task_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'ai.task_get'),
     'mcp.read', 'ai', 'none', false, '/ai/generate',
     '查看生成任务详情', 'Read one generation task', 'active', 3100, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('ai.task_events',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'ai.task_events'),
     'mcp.read', 'ai', 'none', false, '/ai/generate',
     '读取任务过程事件', 'Follow the process events of a task', 'active', 3110, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('ai.task_latest_single',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'ai.task_latest_single'),
     'mcp.read', 'ai', 'none', false, '/ai/generate',
     '查看最近单次生成任务', 'Read the latest single generation task', 'active', 3120, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('ai.batch_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'ai.batch_get'),
     'mcp.read', 'ai', 'none', false, '/ai/generate',
     '查看批量生成进度', 'Read one batch generation run', 'active', 3130, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('ai.batch_limit',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'ai.batch_limit'),
     'mcp.read', 'ai', 'none', false, '/ai/generate',
     '查看批量提交上限', 'Read the batch submit limits', 'active', 3140, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('ai.batch_estimate',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'ai.batch_estimate'),
     'mcp.gen', 'ai', 'none', true, '/ai/generate',
     '预估批量生成成本', 'Estimate a batch generation cost', 'active', 3150, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('judge.runs_page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'judge.runs_page'),
     'mcp.read', 'judge', 'none', false, '/judge/runs',
     '查看评测运行清单', 'Page the evaluation runs', 'active', 3160, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('judge.run_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'judge.run_get'),
     'mcp.read', 'judge', 'none', false, '/judge/runs',
     '查看评测运行详情', 'Read one evaluation run', 'active', 3170, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('judge.scorecard',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'judge.scorecard'),
     'mcp.read', 'judge', 'none', false, '/judge/runs',
     '查看评测计分卡', 'Read the scorecard of a run', 'active', 3180, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('judge.runs_diff',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'judge.runs_diff'),
     'mcp.read', 'judge', 'none', false, '/judge/report',
     '比对两次评测运行', 'Diff two evaluation runs', 'active', 3190, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('judge.evalsets',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'judge.evalsets'),
     'mcp.read', 'judge', 'none', false, '/judge/evalset',
     '查看评测集版本史', 'List evaluation sets and versions', 'active', 3200, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('judge.evalset_samples',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'judge.evalset_samples'),
     'mcp.read', 'judge', 'none', false, '/judge/evalset',
     '查看评测集样本', 'Read the samples of a set version', 'active', 3210, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('judge.rubrics',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'judge.rubrics'),
     'mcp.read', 'judge', 'none', false, '/judge/evalset',
     '查看评审量规', 'List the latest rubric families', 'active', 3220, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('judge.review_queue',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'judge.review_queue'),
     'mcp.read', 'judge', 'none', false, '/judge/report',
     '查看评测复核队列', 'Page the review queue', 'active', 3230, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('skill.page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'skill.page'),
     'mcp.read', 'skills', 'none', false, '/skills',
     '查看技能资产清单', 'Page the skill assets', 'active', 3240, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('skill.market_page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'skill.market_page'),
     'mcp.read', 'skills', 'none', false, '/skill-market',
     '查看技能市场', 'Page the skill marketplace', 'active', 3250, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('tool.page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'tool.page'),
     'mcp.read', 'tools', 'none', false, '/tools',
     '查看工具资产清单', 'Page the tool assets', 'active', 3260, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('plugin.list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'plugin.list'),
     'mcp.read', 'plugins', 'none', false, '/plugins',
     '查看插件清单', 'List installed plugins', 'active', 3270, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
