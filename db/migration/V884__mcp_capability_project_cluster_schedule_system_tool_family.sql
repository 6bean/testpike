-- Project and environment, executor and cluster, schedule and system-management tool family:
-- read the project ledger with its member and environment rows, the executor pool and water
-- level views, the cluster component and scale ledgers, schedule fire history and cron
-- previews, and the user, role, configuration and model-registration rows.
--
-- The registry owns scope, confirmation obligations and the page anchor; endpoint, request
-- shape and write class live on the tool row (single-source shape from the capability foundation).
-- All rows ride mcp.read; the door stamps identity-shaped parameters (userId) from the calling
-- token, so a caller never has to - and is not allowed to - impersonate another member.
--
-- Credential-bearing faces keep the masking the task froze: the enroll-token list serves
-- neither plaintext nor digest, the model rows carry apiKeyMasked only, sensitive system
-- configs arrive masked. Deliberately NOT registered here: config.value (raw string channel,
-- no mask), encrypted environment parameters and env connection secrets (their plaintext
-- exists for the pages only), every write door (project create/archive/purge, member grants,
-- env upsert, user create/reset/unlock, role edits, config writes, enroll token issue and
-- revoke, scheduler run-now) because those mutate the ownership, credential and production
-- surfaces and stay page-driven.
--
-- Replay safety: tool inserts skip names that already exist, capability rows skip keys
-- that already exist.

INSERT INTO tp_tool
    (project_id, name, type, category, description, input_schema,
     exec_kind, exec_spec, status, current_version, version)
VALUES
    (NULL, 'project.page', 2, 'mcp-capability',
     'Page through projects visible to the caller, with keyword and status filters.',
     '{"type":"object","properties":{"userId":{"type":"integer","description":"Member id (optional, the door stamps it from the calling token identity)"},"keyword":{"type":"string","description":"Name filter (optional)"},"status":{"type":"integer","description":"Project status filter (optional)"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 10)"},"sortBy":{"type":"string","description":"Sort key (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/projects'), 3, 1, 0),
    (NULL, 'project.get', 2, 'mcp-capability',
     'Read one project row: owner, status and lifecycle counters.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Project id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/projects/{id}'), 3, 1, 0),
    (NULL, 'project.archived_page', 2, 'mcp-capability',
     'Page the archived projects for restore and purge decisions.',
     '{"type":"object","properties":{"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 10)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/projects/archived'), 3, 1, 0),
    (NULL, 'project.envs_list', 2, 'mcp-capability',
     'List the environments bound to one project (base urls, end types, health state; no connection secrets).',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Project id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/projects/{id}/envs'), 3, 1, 0),
    (NULL, 'project.env_get', 2, 'mcp-capability',
     'Read one environment ledger row by id (the same masked-shape view the project page shows).',
     '{"type":"object","properties":{"envId":{"type":"integer","description":"Environment id"}},"required":["envId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/projects/envs/{envId}'), 3, 1, 0),
    (NULL, 'project.members', 2, 'mcp-capability',
     'List the members of one project with their member roles.',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Project id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/projects/{id}/members'), 3, 1, 0),
    (NULL, 'executor.page', 2, 'mcp-capability',
     'List executors with pool, state and capacity columns.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/executors'), 3, 1, 0),
    (NULL, 'executor.pools', 2, 'mcp-capability',
     'List executor pools with their size and state.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/executors/pools'), 3, 1, 0),
    (NULL, 'executor.tasks', 2, 'mcp-capability',
     'Page the tasks of one executor, narrowed by status group.',
     '{"type":"object","properties":{"executorId":{"type":"integer","description":"Executor id"},"statusGroup":{"type":"string","description":"Status group filter (optional, default all)"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 10)"}},"required":["executorId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/executors/{executorId}/tasks'), 3, 1, 0),
    (NULL, 'executor.water_level', 2, 'mcp-capability',
     'Read the parallel execution water level: running slots, queue depth and limits.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/executors/parallel-water-level'), 3, 1, 0),
    (NULL, 'cluster.components', 2, 'mcp-capability',
     'Read the cluster component ledger: platform components with version and state per node.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/cluster/components'), 3, 1, 0),
    (NULL, 'cluster.scale_plan', 2, 'mcp-capability',
     'Read the current executor pool scale plan (proposed adds and removes, computed only, nothing applied).',
     '{"type":"object","properties":{"budgetUtilization":{"type":"number","description":"Override for the observed budget utilization (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/cluster/pools/scale-plan'), 3, 1, 0),
    (NULL, 'cluster.scale_events', 2, 'mcp-capability',
     'Read recent pool scale events, optionally narrowed by pool key.',
     '{"type":"object","properties":{"poolKey":{"type":"string","description":"Pool key filter (optional)"},"limit":{"type":"integer","description":"Max events to return (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/cluster/pools/scale-events'), 3, 1, 0),
    (NULL, 'cluster.enroll_tokens', 2, 'mcp-capability',
     'List pool-entry tokens with state only: the served row exposes neither plaintext nor digest.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/cluster/enroll-tokens'), 3, 1, 0),
    (NULL, 'schedule.fires_page', 2, 'mcp-capability',
     'Page the schedule fire ledger of one project with kind and status filters.',
     '{"type":"object","properties":{"projectId":{"type":"integer","description":"Project id"},"kind":{"type":"string","description":"Fire kind filter (optional)"},"status":{"type":"string","description":"Fire status filter (optional)"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 20)"}},"required":["projectId"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/schedule/fires'), 3, 1, 0),
    (NULL, 'schedule.cron_preview', 2, 'mcp-capability',
     'Compute the next fire instants for a cron expression (preview only, nothing is persisted).',
     '{"type":"object","properties":{"cron":{"type":"string","description":"Cron expression"},"count":{"type":"integer","description":"How many instants to preview (optional, default 3)"}},"required":["cron"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/schedule/cron-preview'), 3, 1, 0),
    (NULL, 'scheduler.jobs', 2, 'mcp-capability',
     'List the registered scheduled job names.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/scheduler/jobs'), 3, 1, 0),
    (NULL, 'scheduler.health', 2, 'mcp-capability',
     'Read the scheduler heartbeat health view: last beats per job and staleness thresholds.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/scheduler/health'), 3, 1, 0),
    (NULL, 'user.page', 2, 'mcp-capability',
     'Page users with keyword, role and status filters (password material never leaves the door).',
     '{"type":"object","properties":{"keyword":{"type":"string","description":"Name filter (optional)"},"role":{"type":"integer","description":"Role filter (optional)"},"status":{"type":"integer","description":"Status filter (optional)"},"page":{"type":"integer","description":"Page number (optional, default 1)"},"size":{"type":"integer","description":"Page size (optional, default 20)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/users'), 3, 1, 0),
    (NULL, 'role.page', 2, 'mcp-capability',
     'List roles with their codes and states.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/roles'), 3, 1, 0),
    (NULL, 'role.perms_catalog', 2, 'mcp-capability',
     'Read the permission catalog grouped by function, the source the role editor renders.',
     '{"type":"object","properties":{}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/roles/perms/catalog'), 3, 1, 0),
    (NULL, 'config.page', 2, 'mcp-capability',
     'List system configurations by group; sensitive rows arrive masked, never plaintext.',
     '{"type":"object","properties":{"groupName":{"type":"string","description":"Group filter (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/configs'), 3, 1, 0),
    (NULL, 'llm.configs_page', 2, 'mcp-capability',
     'List registered model rows with masked keys only (apiKeyMasked), optionally narrowed by model type.',
     '{"type":"object","properties":{"modelType":{"type":"integer","description":"Model type filter (optional)"}}}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/llm-configs'), 3, 1, 0),
    (NULL, 'llm.projection', 2, 'mcp-capability',
     'Read the credential-free projection row of one model config (what the dialog pass-through door exposes).',
     '{"type":"object","properties":{"id":{"type":"integer","description":"Model config id"}},"required":["id"]}'::jsonb,
     1, jsonb_build_object('method', 'GET', 'url', '/internal/llm-configs/{id}/projection'), 3, 1, 0)
ON CONFLICT (COALESCE(project_id, 0), name) DO NOTHING;

INSERT INTO tp_mcp_capability
    (capability_key, tool_id, scope, rbac_domain, confirm_mode, idempotent_required,
     page_anchor, title_zh, title_en, status, sort_no, expose_status)
VALUES
    ('project.page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'project.page'),
     'mcp.read', 'project', 'none', false, '/projects',
     '查看项目清单', 'Page the projects', 'active', 3280, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('project.get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'project.get'),
     'mcp.read', 'project', 'none', false, '/projects',
     '查看项目详情', 'Read one project', 'active', 3290, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('project.archived_page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'project.archived_page'),
     'mcp.read', 'project', 'none', false, '/projects',
     '查看归档项目清单', 'Page the archived projects', 'active', 3300, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('project.envs_list',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'project.envs_list'),
     'mcp.read', 'project', 'none', false, '/projects',
     '查看项目环境清单', 'List the environments of a project', 'active', 3310, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('project.env_get',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'project.env_get'),
     'mcp.read', 'project', 'none', false, '/projects',
     '查看环境详情', 'Read one environment row', 'active', 3320, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('project.members',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'project.members'),
     'mcp.read', 'project', 'none', false, '/projects',
     '查看项目成员', 'List the members of a project', 'active', 3330, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('executor.page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'executor.page'),
     'mcp.read', 'executor', 'none', false, '/execution/pools',
     '查看执行器清单', 'List the executors', 'active', 3340, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('executor.pools',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'executor.pools'),
     'mcp.read', 'executor', 'none', false, '/execution/pools',
     '查看执行器池', 'List the executor pools', 'active', 3350, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('executor.tasks',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'executor.tasks'),
     'mcp.read', 'executor', 'none', false, '/execution/pools',
     '查看执行器任务', 'Page the tasks of an executor', 'active', 3360, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('executor.water_level',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'executor.water_level'),
     'mcp.read', 'executor', 'none', false, '/execution/pools',
     '查看并行水位', 'Read the parallel water level', 'active', 3370, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('cluster.components',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'cluster.components'),
     'mcp.read', 'cluster', 'none', false, '/cluster/upgrade',
     '查看集群部件台账', 'Read the component ledger', 'active', 3380, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('cluster.scale_plan',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'cluster.scale_plan'),
     'mcp.read', 'cluster', 'none', false, '/cluster/upgrade',
     '查看扩缩容计划', 'Read the pool scale plan', 'active', 3390, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('cluster.scale_events',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'cluster.scale_events'),
     'mcp.read', 'cluster', 'none', false, '/cluster/upgrade',
     '查看扩缩容事件', 'Read recent scale events', 'active', 3400, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('cluster.enroll_tokens',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'cluster.enroll_tokens'),
     'mcp.read', 'cluster', 'none', false, '/cluster/upgrade',
     '查看入池令牌状态', 'List enroll tokens (state only)', 'active', 3410, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('schedule.fires_page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'schedule.fires_page'),
     'mcp.read', 'schedule', 'none', false, '/schedule/fires',
     '查看调度触发账', 'Page the schedule fires', 'active', 3420, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('schedule.cron_preview',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'schedule.cron_preview'),
     'mcp.read', 'schedule', 'none', false, '/schedule/fires',
     '预览调度表达式', 'Preview cron fire instants', 'active', 3430, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('scheduler.jobs',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'scheduler.jobs'),
     'mcp.read', 'schedule', 'none', false, '/scheduler-health',
     '查看调度作业清单', 'List the scheduled jobs', 'active', 3440, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('scheduler.health',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'scheduler.health'),
     'mcp.read', 'schedule', 'none', false, '/scheduler-health',
     '查看调度器心跳', 'Read the scheduler health', 'active', 3450, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('user.page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'user.page'),
     'mcp.read', 'user', 'none', false, '/users',
     '查看用户清单', 'Page the users', 'active', 3460, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('role.page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'role.page'),
     'mcp.read', 'rbac', 'none', false, '/roles',
     '查看角色清单', 'List the roles', 'active', 3470, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('role.perms_catalog',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'role.perms_catalog'),
     'mcp.read', 'rbac', 'none', false, '/roles',
     '查看权限目录', 'Read the permission catalog', 'active', 3480, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('config.page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'config.page'),
     'mcp.read', 'config', 'none', false, '/configs',
     '查看系统配置清单', 'List the system configurations', 'active', 3490, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('llm.configs_page',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'llm.configs_page'),
     'mcp.read', 'llmconfig', 'none', false, '/llm-configs',
     '查看模型接入清单', 'List the model rows (masked keys)', 'active', 3500, 'exposed'), -- no-cjk-keep: bilingual seed title (R79 business data)
    ('llm.projection',
     (SELECT id FROM tp_tool WHERE project_id IS NULL AND name = 'llm.projection'),
     'mcp.read', 'llmconfig', 'none', false, '/llm-configs',
     '查看模型脱敏投影', 'Read a credential-free model projection', 'active', 3510, 'exposed') -- no-cjk-keep: bilingual seed title (R79 business data)
ON CONFLICT (capability_key) DO NOTHING;
