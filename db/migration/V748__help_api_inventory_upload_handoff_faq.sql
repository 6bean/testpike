-- Migration V748: the interface-inventory chapter gains the upload handoff
-- route. Uploading a contract now ends with a success receipt that names the
-- destination where its endpoints become runnable requests ("API Test" page,
-- "Import from API Doc" wizard; collections are auto-created/selected from
-- endpoint tags). R61 requires the chapter to change in the same batch as the
-- behaviour; every quoted word is the literal label rendered on screen.
-- Idempotent: the WHERE guard matches a phrase that only exists before the
-- first application, so a second run changes nothing.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(
      body_md,
      '- 下拉里没有契约？——该项目还没上传过 OpenAPI 契约；就在本页右上角「上传契约」或「从 URL 拉取」建第一份（需求文档页的契约卡已并入本页）。', -- no-cjk-keep: help chapter content (zh-first seed)
      '- 下拉里没有契约？——该项目还没上传过 OpenAPI 契约；就在本页右上角「上传契约」或「从 URL 拉取」建第一份（需求文档页的契约卡已并入本页）。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
      '- 上传回执成功后，这些端点怎么变成接口集里能跑的请求？——回执里那句去向就是路径：打开左侧菜单「API 测试」页，点「从接口文档导入」，选中这份契约、按端点勾选后批量生成请求；接口集按端点标签自动创建或选用（端点没有标签时按契约名建根集），不需要先手工建集。'), -- no-cjk-keep: help chapter content (zh-first seed)
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'T'
  AND title = '接口清单：契约端点逐条对账资产与覆盖' -- no-cjk-keep: anchor title is business data (zh row identity)
  AND body_md NOT LIKE '%怎么变成接口集里能跑的请求%'; -- no-cjk-keep: idempotency marker in chapter text
