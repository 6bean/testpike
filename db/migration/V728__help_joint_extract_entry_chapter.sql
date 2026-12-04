-- Migration V728: help-chapter addendum for the joint-extraction entry on the
-- document list (whole-set extraction button added with the joint-set batch:
-- check at least two documents of one set, one click dispatches the bundled
-- run and opens the extraction preview of the set's main document).
--
-- Why this edit exists:
-- - the batch bar now offers a second set-level action next to "Remove from
--   set"; a first-time user must find, on the extraction help chapter, which
--   rows to check and what the click does. The body quotes the exact
--   on-screen literals and the entry path, written in the user's point of
--   view (behaviour and chapter travel together).
--
-- Shape: append-style UPDATE with a NOT LIKE guard (V727 precedent) — zero
-- writes on replay, composes with other pending appends to this chapter.
-- Upgrade path: row content only, no schema change, no config key change.

UPDATE tp_help_doc
   SET body_md = body_md || '

## 怎么发起联合提取
单份文档的提取按钮只处理这一份文档；要把多份文档（例如需求说明正文加原型图说明）合在一起提取时，用「联合提取」：

1. **归入同一个文档集**：在「文档管理 → 文档列表」勾选要一起提取的文档，点批量操作条里的「归入文档集」，选择或新建一个文档集。
2. **勾选同一文档集内的至少 2 份文档**：勾选后点批量操作条里的「联合提取」按钮。按钮在未满足条件时会置灰，鼠标悬停会提示还差什么（例如勾选的文档分属不同文档集）。
3. **查看提取结果**：点击后系统对整个文档集发起一次联合提取，并自动打开提取预览。联合提取会把各文档的内容放在一起比对：同一需求点在不同文档里写出互相冲突的表述时，预览的「矛盾记录」列会出现卡片；表述存在多种读法的标题会带「歧义」标记。

常见问题：
- 联合提取和我在文档行上点的「提取」有什么区别？——行内「提取」只处理这一份文档；「联合提取」把文档集内所有文档当作一份材料一起处理，冲突与歧义也在这个范围内判定。
- 按钮一直置灰点不动？——看悬停提示：常见原因是勾选不足 2 份，或勾选的文档来自不同文档集。把目标文档先归入同一个文档集，再勾选其中至少 2 份即可。
- 发起后提示「联合提取未能发起」？——该文档集可能还没有可提取的文档（例如都还在解析中或已全部移出），按提示回到「文档列表」确认集合内有已解析完成的文档后重试。',
       updated_at = now()
 WHERE domain_code = 'F' AND title = '上传文档，自动提取需求点'
   AND body_md NOT LIKE '%怎么发起联合提取%';
