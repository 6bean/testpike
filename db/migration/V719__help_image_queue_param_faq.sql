-- One more question for the picture-text confirmation queue chapter (domain F).
-- The live row measured 1491 non-space characters against the R61 floor of
-- 1500, so the chapter stayed below the quality gate for nine characters.
-- Rather than shrinking the floor, the chapter gains the FAQ its readers
-- actually need: which parameters move the queue size, where they live and
-- when a change takes effect. Idempotent on replay: the guard predicate
-- matches only rows that do not carry the new question yet.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = body_md || chr(10) || $ffaq$- 队列候选太多看不过来，或者太少对不上号，调哪里？ 两个参数控制队列体量：doc.image.match.top-k 决定每张图最多取回多少个候选章节（默认 5），doc.image.match.queue-floor 决定进入队列的最低相似度（默认 0.35）。在「系统设置 → 参数设置」修改，保存后立即生效，影响之后产生的候选。
$ffaq$::text,
    updated_at = now()
WHERE domain_code = 'F'
  AND title = '原型图与章节对不上号？图文确认队列逐行定夺'
  AND body_md NOT LIKE '%队列候选太多看不过来%';
