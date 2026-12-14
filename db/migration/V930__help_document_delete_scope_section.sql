-- Migration V930: the requirement-extraction help chapter documents what
-- deleting a document removes together with it (knowledge copies always,
-- requirement points and linked cases by explicit choice) in both language
-- rows. Guarded by the absence of the new heading so a replay is a zero-write
-- no-op. Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(body_md, '## 常见问题', E'## 删除文档会一并删掉什么\n删除文档时，原件、解析分块、内嵌图片与提取记录随文档一起删除；由这份文档入库的知识库条目也会同步删除，已删除的内容不会再被检索或注入生成。\n弹窗里另有两项可勾选的同步删除，由你决定：\n- 需求点：勾选后，由这份文档入库的需求点一并删除；不勾选则需求点保留，只清掉它的来源标注（原文回跳会显示来源文档已删除）。\n- 用例（含用例步骤）：勾选后，与这些需求点关联的用例及其步骤一并删除（删除后可在回收站恢复）；不勾选则用例保留。只勾需求点而不勾用例时，保留用例与所删需求点的关联会解除。\n删掉文档后再上传改版，会作为一份新文档处理，不会自动挂到旧需求点或旧用例上；需要把旧需求点重新关联到新文档时，在需求点管理里用「重新关联原文」或「批量重新关联原文」。\n\n## 常见问题') || '## 常见问题', -- no-cjk-keep: zh help corpus section text and heading guard
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'F'
  AND sort_no = 1
  AND lang = 'zh'
  AND body_md NOT LIKE '%删除文档会一并删掉什么%'; -- no-cjk-keep: zh help corpus, idempotency guard

UPDATE tp_help_doc
SET body_md = replace(body_md, '## Frequently asked questions', E'## What deleting a document removes with it\nDeleting a document removes the original file, parsed chunks, embedded pictures and extraction records together with the document; the knowledge-base entries ingested from this document are always removed at the same time, so deleted content is never searched or injected into generation again.\nThe confirmation dialog offers two optional removals for you to choose:\n- Requirement points: when ticked, the requirement points stored from this document are removed with it; when left unticked they stay, and only their source mark is cleared (the original-text jump shows that the source document was deleted).\n- Test cases (with steps): when ticked, the test cases linked to those requirement points are removed together with their steps (restorable from the recycle bin); when left unticked the cases stay. If requirement points are ticked while cases are not, the links between kept cases and the removed requirement points are released.\nUploading a revised document after deleting the old one is handled as a new document and never automatically attaches to old requirement points or cases; to link an old requirement point to the new document, use "Re-anchor to source" (or "Batch re-anchor to source") on the requirement point management page.\n\n## Frequently asked questions') || '## Frequently asked questions',
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'F'
  AND sort_no = 1
  AND lang = 'en'
  AND body_md NOT LIKE '%What deleting a document removes with it%';
