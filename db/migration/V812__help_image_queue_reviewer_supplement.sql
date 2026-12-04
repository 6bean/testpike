-- Behavior change of the picture-text confirmation queue: the summary card is
-- generated from page structure and capped, so the queue now accepts a reviewer
-- supplement of the picture that travels into downstream generation. Both
-- language tracks move together and the version pair follows.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(body_md,
        '摘要还没生成时窗内可一键补齐。', -- no-cjk-keep: help chapter body text (user-facing business content)
        '摘要还没生成时窗内可一键补齐。摘要卡是按页面结构生成的六节摘要，画面细节可能没写全：在对比窗的「人工补充」里补上你看到、摘要没写的关键信息，保存后挂接，补的内容会随摘要一起进入需求提取与用例生成。'), -- no-cjk-keep: help chapter body text (user-facing business content)
    version = '1.3',
    updated_at = now()
WHERE domain_code = 'F' AND title = '原型图与章节对不上号？图文确认队列逐行定夺' AND lang = 'zh' -- no-cjk-keep: existing help chapter title anchor row
  AND body_md NOT LIKE '%人工补充%里补上%'; -- no-cjk-keep: idempotency marker is the inserted sentence

UPDATE tp_help_doc
SET body_md = replace(body_md, 'when the summary is missing, fill it in from the same window.',
        'when the summary is missing, fill it in from the same window. The card is a six-section summary built from page structure, so fine details may be missing: add what you see but the summary omits under "Reviewer supplement" in the comparison window, save it, then attach — the supplement travels into requirement extraction and case generation together with the summary.'),
    version = '1.3',
    updated_at = now()
WHERE domain_code = 'F' AND lang = 'en'
  AND title LIKE 'Prototype images don%match chapters%'
  AND body_md NOT LIKE '%Reviewer supplement%in the comparison window%';
