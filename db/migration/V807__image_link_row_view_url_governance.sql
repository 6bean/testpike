-- Registration closure for the original-picture read of one confirmation-queue
-- row: the reviewer checks the very picture behind a picture name before
-- answering, so the queue page needs a read door per ledger row. The door is
-- closed to the dialogue channel until its data visibility is aligned with the
-- owning page (same verdict as the sibling queue reads), and it changes no
-- reachability for the page flow (admin bridge is the internal caller).
INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/documents/{documentId}/image-links/{linkId}/view-url', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看') -- no-cjk-keep: governance reason is the reader-facing refusal text of the dialogue channel (seed content, existing convention)
ON CONFLICT (endpoint_key) DO NOTHING;
