-- Open the single-document read to the dialog door by anchoring it on its own row.
--
-- The entry shipped closed ("data visibility not yet aligned with the page") because the endpoint
-- takes only the document id while the capability declared a project id that no door could check.
-- The ownership question now has one honest answer: the document row itself carries its owning
-- project (tp_document.project_id), so this family registers a row bridge
-- (core document/domain/component/DocumentRowProjectLookup) and the door resolves that row and
-- applies the same membership check every other anchored read goes through.
--
-- The capability schema follows the door: the document id alone is required, the project is
-- derived from the row (a client no longer passes a project the endpoint never accepted).
--
-- Named verification for this entry: DocumentRowProjectLookupTest (owning project opens, foreign
-- project refused, missing row refused) and the live capability probe doc.get spectrum.
--
-- Replay safety: both statements are guarded and idempotent.

UPDATE tp_ai_api_access_governance
   SET reachable = 1,
       scope_verified = 1,
       row_owner_entity = 'document',
       row_owner_id_param = 'id',
       exclude_reason = NULL,
       ai_desc = '文档域的只读条目（与页面登录用户可见面同宽，内容不含凭证材料）；返回结构以该接口自身定义为准，读不到内容时如实说明。', -- no-cjk-keep: reader-facing seed text (R79 business data)
       updated_at = now()
 WHERE endpoint_key = 'GET /internal/documents/{id}'
   AND (row_owner_entity IS DISTINCT FROM 'document'
        OR row_owner_id_param IS DISTINCT FROM 'id'
        OR reachable = 0
        OR scope_verified = 0);

UPDATE tp_tool
   SET input_schema = '{"type":"object","properties":{"id":{"type":"integer","description":"Document id"}},"required":["id"]}'::jsonb,
       version = version + 1
 WHERE project_id IS NULL
   AND name = 'doc.get'
   AND input_schema::text LIKE '%"project_id"%';
