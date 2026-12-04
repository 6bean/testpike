-- Top-up segment for the picture-text confirmation queue help chapter.
-- The shipped chapter sat a little below the quality floor, so this
-- append-style segment (house shape of the parsed precedents) adds one more
-- question operators actually ask when the queue looks empty. The NOT LIKE
-- guard keeps replay idempotent: a second run changes nothing.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = body_md || '
- 队列里一行都没有，是不是没生效？ 有三种正常情况：原型图里没画到对应章节（先补图或补文档再重新解析）、系统已把结构明确的候选全部自动挂接完（去章节树看已挂接标记）、或文档刚上传还没跑完解析（稍后刷新本页）。若确认原型图有明显可挂接的内容却长期零候选，把项目名与该文档编号反馈给平台管理员核对解析记录。',
    updated_at = now()
WHERE domain_code = 'F' AND title = '原型图与章节对不上号？图文确认队列逐行定夺'
  AND body_md NOT LIKE '%队列里一行都没有，是不是没生效%';
