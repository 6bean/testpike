-- Help chapter update for the vision analysis controls released with the image
-- queue: single-picture re-extract, the OCR text tab, the missing-word list,
-- the per-section truncation marker and the vision analysis ledger. Both
-- language tracks move together and the version pair follows.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(body_md,
        '补的内容会随摘要一起进入需求提取与用例生成。', -- no-cjk-keep: help chapter body text (user-facing business content)
        '补的内容会随摘要一起进入需求提取与用例生成。队列行和对比窗都能点「重新提取」只重做这一张图的摘要，不影响整篇文档与其他图；这张图已有一轮在跑时再点会提示当前状态，等这一轮结束再点。对比窗里还有「OCR 文本」页签，可复制或与摘要逐句对照；摘要下方的「图里有、摘要没写」以 OCR 读出的文本为准，列出图上出现而摘要漏掉的词，点任意一个词会填进人工补充框。摘要按六个小节分别限量，某一节超长时该节末尾写「【本节超长已截断；保留前 N 字】」，标注编号的那一节不随总量截断。想看本文档每次识图的记录，点工具条「视觉分析」打开台账，逐条列出功能、状态、耗时与用量；原型摘要面可走「重新提取」重做，其余面会写明没有单独重做入口的原因。'), -- no-cjk-keep: help chapter body text (user-facing business content)
    version = '1.4',
    updated_at = now()
WHERE domain_code = 'F' AND title = '原型图与章节对不上号？图文确认队列逐行定夺' AND lang = 'zh' -- no-cjk-keep: existing help chapter title anchor row
  AND body_md NOT LIKE '%OCR 文本%页签%'; -- no-cjk-keep: idempotency marker is the inserted sentence

UPDATE tp_help_doc
SET body_md = body_md || E'\n- 摘要里少了图上明明有的字？ 「图里有、摘要没写」清单就是用来对照的：以 OCR 读出的文本为准，列出图上出现而摘要漏掉的词，点词即可补入人工补充框；这张图没有留档的 OCR 文本时，清单会写明原因并给出重新解析的入口。', -- no-cjk-keep: help chapter body text (user-facing business content)
    version = '1.4',
    updated_at = now()
WHERE domain_code = 'F' AND title = '原型图与章节对不上号？图文确认队列逐行定夺' AND lang = 'zh' -- no-cjk-keep: existing help chapter title anchor row
  AND body_md NOT LIKE '%摘要里少了图上明明有的字%'; -- no-cjk-keep: idempotency marker is the inserted question

UPDATE tp_help_doc
SET body_md = replace(body_md,
        'the supplement travels into requirement extraction and case generation together with the summary.',
        'the supplement travels into requirement extraction and case generation together with the summary. Both the queue row and the comparison window offer "Re-extract" to redo only this picture''s summary; the rest of the document and the other pictures stay untouched, and if this picture already has a run in progress the button tells you the current state so you can wait for it to finish. The comparison window also has an "OCR text" tab you can copy from or read against the summary line by line; below the summary, "In the picture but not in the summary" is built from the OCR text and lists words that appear in the picture but were left out of the summary — click any word to drop it into the reviewer supplement box. The summary is capped per section, so an over-long section ends with "[This section was truncated; the first N characters are kept]", while the numbered-annotation section is never cut by the total cap. To review every recognition run on this document, click "Vision analysis" in the toolbar: the ledger lists feature, state, elapsed time and usage per run; the prototype-summary face can be redone through "Re-extract", and the other faces state why they have no separate redo entry.'),
    version = '1.4',
    updated_at = now()
WHERE domain_code = 'F' AND lang = 'en'
  AND title LIKE 'Prototype images don%match chapters%'
  AND body_md NOT LIKE '%OCR text%tab you can copy%';

UPDATE tp_help_doc
SET body_md = body_md || E'\n- A word is visible in the picture but missing from the summary? The "In the picture but not in the summary" list is there for exactly that: it uses the OCR text as the reference and lists words that appear in the picture but were left out of the summary; click a word to add it to the reviewer supplement box. When this picture has no archived OCR text, the list says why and gives the entry to re-parse it.',
    version = '1.4',
    updated_at = now()
WHERE domain_code = 'F' AND lang = 'en'
  AND title LIKE 'Prototype images don%match chapters%'
  AND body_md NOT LIKE '%A word is visible in the picture but missing from the summary%';
