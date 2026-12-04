-- Behavior change of the picture-text confirmation queue: the matched-chapter
-- cell now opens one comparison window (picture / source chapter / summary side
-- by side) with the verdict and a summary fill-in inside it, so both language
-- tracks move together and the version pair follows.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(body_md,
        '看完关掉就回到队列继续处理。', -- no-cjk-keep: help chapter body text (user-facing business content)
        '看完关掉就回到队列继续处理。想同时对照，点该行的章节名，同一个窗口里并排放着原图、原文档和摘要，可直接挂接或拒绝；摘要还没生成时窗内可一键补齐。'), -- no-cjk-keep: help chapter body text (user-facing business content)
    version = '1.2',
    updated_at = now()
WHERE domain_code = 'F' AND title = '原型图与章节对不上号？图文确认队列逐行定夺' AND lang = 'zh' -- no-cjk-keep: existing help chapter title anchor row
  AND body_md NOT LIKE '%同一个窗口里并排放着%'; -- no-cjk-keep: idempotency marker is the inserted sentence

UPDATE tp_help_doc
SET body_md = replace(body_md, 'close it and the queue is right there to continue.',
        'close it and the queue is right there to continue. To compare the three at once, click the chapter name in the row: one window shows the picture, the source chapter and the summary side by side, and you can attach or reject right there; when the summary is missing, fill it in from the same window.'),
    version = '1.2',
    updated_at = now()
WHERE domain_code = 'F' AND lang = 'en'
  AND title LIKE 'Prototype images don%match chapters%'
  AND body_md NOT LIKE '%the summary side by side%';
