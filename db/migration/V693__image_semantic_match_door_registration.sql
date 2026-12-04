-- Registration closure for the picture-text semantic matching doors landed with
-- the prototype-picture batch: the ai-service matching leg reaches core through
-- two new internal endpoints (read the pictures awaiting a chapter match, book
-- one picture's ranked candidates). Both stay closed to the dialogue channel —
-- the read face has not had its data visibility aligned with the owning page
-- and the write face mutates the matching ledger, which requires its own named
-- verification before it can be driven from a conversation. No reachability
-- change for the matching leg itself; it authenticates as the internal caller.
INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/documents/{documentId}/image-links/pending-targets', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'),
    ('POST /internal/documents/{documentId}/image-links/semantic-candidates', 0, 0, NULL, '变更类操作暂未开放到对话，请在对应功能页面执行')
ON CONFLICT (endpoint_key) DO NOTHING;
