-- Registration closure for the document image channel endpoints landed with the
-- upload-format extension batch: the seven internal endpoints under
-- /internal/documents (parse event/run reads, original and per-asset view
-- urls, parse-result and reparse writes) reached the runtime catalog without
-- governance rows, so
-- the dialogue door refused them with the raw "not reviewed" wall. Each entry
-- now carries an explicit verdict: the read faces are closed until their data
-- visibility is aligned with the owning page, the write faces stay closed
-- because mutation of documents through the dialogue channel requires its own
-- named verification. No reachability change; opening any closed entry later
-- still needs the per-entry rule (11-05).
INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/documents/{id}/image-parse-events', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'),
    ('GET /internal/documents/{id}/image-parse-runs', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'),
    ('GET /internal/documents/{id}/original-view-url', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'),
    ('POST /internal/documents/{id}/parse-result', 0, 0, NULL, '变更类操作暂未开放到对话，请在对应功能页面执行'),
    ('POST /internal/documents/{id}/reparse', 0, 0, NULL, '变更类操作暂未开放到对话，请在对应功能页面执行'),
    ('GET /internal/documents/images/{assetId}/view-url', 0, 0, NULL, '该查询的数据可见范围尚未与页面对齐，暂未开放到对话，请在对应功能页面查看'),
    ('POST /internal/documents/images/{assetId}/parse-result', 0, 0, NULL, '变更类操作暂未开放到对话，请在对应功能页面执行')
ON CONFLICT (endpoint_key) DO NOTHING;
