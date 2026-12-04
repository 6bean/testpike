-- Picture-text queue channel badges now read as plain business words.
-- Why: the old badge wording carried an internal design shorthand that
-- reviewers working the confirmation queue cannot act on, and the help
-- chapter must name things with the same words the table shows.
-- Replay behaviour: one conditional UPDATE scoped to the queue chapter.
-- A second run matches nothing (guard on the old wording), hand-edited
-- chapters without those words are never touched, and fresh installs land
-- on the same result because this file replays right after the seed.
UPDATE tp_help_doc
SET body_md = replace(replace(replace(replace(replace(replace(body_md,
        '结构锚直挂 / 语义相似', '位置自动匹配 / 内容相似匹配'),
        '语义相似通道', '内容相似匹配通道'),
        '结构锚直挂（置信度 100%）', '位置自动匹配（置信度 100%）'),
        '按结构位置直接挂接', '按结构位置自动挂接'),
        '语义相似', '内容相似'),
        '结构锚直挂', '位置自动匹配')
WHERE domain_code = 'F'
  AND title = '原型图与章节对不上号？图文确认队列逐行定夺'
  AND (body_md LIKE '%结构锚直挂%' OR body_md LIKE '%语义相似%');
