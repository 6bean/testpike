-- Behavior change of the picture-text confirmation queue: the picture name in
-- each row now opens the stored original, so a reviewer can judge the picture
-- itself instead of trusting the summary. Both language tracks are updated in
-- one migration (a one-sided edit desyncs the pair) and the version pair moves
-- together; the NOT LIKE guard keeps a replay a no-op.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(body_md,
        '和置信度百分比。', -- no-cjk-keep: help chapter body text (user-facing business content)
        '和置信度百分比。想看清这张图到底画了什么，直接点图片名称，会弹出原图查看，看完关掉就回到队列继续处理。'), -- no-cjk-keep: help chapter body text (user-facing business content)
    version = '1.1',
    updated_at = now()
WHERE domain_code = 'F' AND title = '原型图与章节对不上号？图文确认队列逐行定夺' AND lang = 'zh' -- no-cjk-keep: existing help chapter title anchor row
  AND body_md NOT LIKE '%直接点图片名称%'; -- no-cjk-keep: idempotency marker is the inserted sentence

UPDATE tp_help_doc
SET body_md = replace(body_md, 'and confidence percentage.',
        'and confidence percentage. To see what the picture actually shows, click its name to open the original image; close it and the queue is right there to continue.'),
    version = '1.1',
    updated_at = now()
WHERE domain_code = 'F' AND lang = 'en'
  AND title LIKE 'Prototype images don%match chapters%'
  AND body_md NOT LIKE '%click its name to open the original image%';
