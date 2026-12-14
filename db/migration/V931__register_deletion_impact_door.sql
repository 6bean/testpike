-- Governance registration for the document delete-impact preview door.
-- The document delete confirmation dialog asks this endpoint for the counts of
-- derived requirement points, linked cases and knowledge copies before the
-- operator ticks the optional removal choices. It stays closed to the
-- assistant face: the dialogue has no document deletion flow, and opening a
-- second read path over the same derived-asset counts would need its own named
-- verification before it may be advertised (per-entry rule, 2026-11-05).
INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/documents/{id}/deletion-impact', 0, 0, NULL,
     '页面删除确认弹窗助手：仅用于「删除文档」对话框展示将一并删除的数据数量；对话面不提供文档删除流程，不开放到对话') -- no-cjk-keep: seeded governance refusal reason (operator-facing business data)
ON CONFLICT (endpoint_key) DO NOTHING;
