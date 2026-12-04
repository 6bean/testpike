-- Registration closure for the picture-text confirmation queue doors landed
-- with the prototype-picture batch: the confirmation page reads the ledger
-- through one new query door and the two human clicks reach the ledger
-- through two named write doors (confirm / reject, guarded against
-- cross-document clicks inside the ledger). All three stay closed to the
-- dialogue channel — the queue read face has not had its data visibility
-- aligned with the owning page, and the two click faces mutate the matching
-- ledger, which needs its own named verification before a conversation can
-- drive it. The page flow (admin bridge) consumes these doors as the
-- internal caller; no reachability change for the matching legs themselves.
INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/documents/{documentId}/image-links/queue', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'),
    ('POST /internal/documents/{documentId}/image-links/{linkId}/confirm', 0, 0, NULL, '变更类操作暂未开放到对话，请在对应功能页面执行'),
    ('POST /internal/documents/{documentId}/image-links/{linkId}/reject', 0, 0, NULL, '变更类操作暂未开放到对话，请在对应功能页面执行')
ON CONFLICT (endpoint_key) DO NOTHING;
