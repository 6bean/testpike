-- Governance registration for the document-to-requirements hand-off door.
-- The document row's "view requirement points" action asks this endpoint for the
-- ids of the points adopted from that document's preview, then lands the operator
-- on the requirement list with its structured id allow-list. It stays closed to
-- the assistant face: the dialogue already reads requirements through
-- GET /internal/requirements, and a second read path would need its own named
-- verification before it may be advertised (per-entry rule, 2026-11-05).
INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/requirements/ids', 0, 0,
     '按项目范围查询某个来源（如 doc:<id>）下已采纳的需求点 id 清单', -- no-cjk-keep: seeded governance description (operator-facing business data)
     '页面深链助手：文档行「查看需求点」用它落到需求点列表；对话面查询需求点走需求点列表口，不重复开放') -- no-cjk-keep: seeded governance refusal reason (operator-facing business data)
ON CONFLICT (endpoint_key) DO NOTHING;
