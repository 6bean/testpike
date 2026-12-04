-- Migration V727: help-chapter addendum for the extraction-preview conflict
-- adoption door and the ambiguity marks (both landed with the joint-set
-- extraction batch: cross-document conflicts surface as cards closed with
-- ONE click per face, ambiguous spans carry a visible count marker).
--
-- Why this edit exists:
-- - the preview now grows a conflict column and an ambiguity tag on titles;
--   a first-time user meeting either affordance must find, on the extraction
--   page help chapter, what it means and what to click. The body below
--   quotes the exact on-screen literals and the entry path, written in the
--   user's point of view (behaviour and chapter travel together).
--
-- Shape: append-style UPDATE with a NOT LIKE guard (V607 precedent) — zero
-- writes on replay, composes with other pending appends to this chapter.
-- Upgrade path: row content only, no schema change, no config key change.

UPDATE tp_help_doc
   SET body_md = body_md || '

## 提取预览里的「矛盾记录」列怎么处理
联合多份文档发起提取时，同一个需求点在不同文档里可能写出互相冲突的表述（例如两份文档给同一字段写了不同的长度上限）。系统把这类冲突整理成「矛盾记录」卡，列在提取预览表格的「矛盾记录」列——该列只在本轮提取确实发现冲突时出现，没有冲突时表格保持原样。
- **看冲突**：每张卡片按参与文档逐行列出各自的原文表述，每行右侧配一个「采用这一条」按钮。
- **做选择**：点某一行旁的「采用这一条」即选定保留该文档的表述，点击直接提交，没有后续步骤；成功后提示「矛盾记录「××」已采用所选口径，预览同步更新」。
- **选择的效果**：所选表述会替换该矛盾卡涉及的全部预览条目内容，确认入库时按选定表述保存。
- **改主意**：选定后卡片显示绿色「已采用」标记；想换另一份文档的表述，重新打开提取预览在卡片上直接改选即可，新选择覆盖前一次。
- **暂不处理**：矛盾卡不阻塞其他条目的勾选入库；未处理的条目按系统给出的默认表述保留，入库前可在预览里逐条再过目。

## 标题旁的「歧义」标记是什么意思
需求点标题右侧出现黄色「歧义」数字标记，表示这段描述在原文里存在多种可理解方式（例如指代不清、同一句结合上下文可读出了两种含义），数字是歧义处的数量；把鼠标停在标记上即可逐条查看每处歧义的原文描述。歧义标记只做提醒，不要求任何操作：认可当前理解就直接勾选入库；两种理解差别较大时，建议先对照「来源原文」列确认，或修正原文档后重新提取。

- 矛盾记录和歧义标记是一回事吗？——不是。矛盾=不同文档对同一件事表述冲突，需要点「采用这一条」定一个保留；歧义=单处原文自身读法不唯一，只提醒、不需要操作。
- 为什么我的提取预览没有「矛盾记录」列？——该列只在联合提取发现跨文档冲突时出现；单文档提取或本轮没有冲突时不显示。
- 点了「采用这一条」按钮变灰没反应？——同一时刻只允许提交一个选择，按钮短暂置灰表示正在处理；若最终提示失败，错误信息会点名是哪条矛盾记录，按提示在「提取预览」里重新选择要保留的表述再提交即可。',
       updated_at = now()
 WHERE domain_code = 'F' AND title = '上传文档，自动提取需求点'
   AND body_md NOT LIKE '%「矛盾记录」列怎么处理%';

-- Grow the picture-text confirmation queue chapter past the beginner-detail
-- floor with one more real FAQ (which documents a linked image feeds).
-- Same append-with-guard shape: zero writes on replay.

UPDATE tp_help_doc
   SET body_md = body_md || '
- 挂接好的图什么时候开始起作用？——从下一次需求提取和用例生成开始生效：已挂接的图示会被提取与生成引用，用例步骤里能看到对应原型页的字段与校验提示；之前已入库的结果不会被自动改写，需要按新图示更新时重跑一次提取即可。',
       updated_at = now()
 WHERE domain_code = 'F' AND title = '原型图与章节对不上号？图文确认队列逐行定夺'
   AND body_md NOT LIKE '%挂接好的图什么时候开始起作用%';
