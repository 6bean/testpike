-- Migration: semantic duplicate detection for requirement points.
--
-- Why this file exists:
--   The merge ring only ever saw rows whose titles matched verbatim, so a rule
--   restated under another wording survived as a second requirement point and
--   the same rule was later expanded into near-duplicate test cases. These two
--   keys widen the candidate set the shared merge ring confirms:
--     ai.doc.merge-similarity.enabled      on  = cluster by stated-rule and
--                                                title similarity
--                                           off = shipped exact-title grouping
--                                                (zero drift)
--     ai.doc.merge-similarity-threshold     cut for the clustered candidates,
--                                           allowed 0.5~1.0, factory 0.90.
--   The factory cut was measured on the live cohort: 0.90 keeps reworded
--   restatements of one rule and leaves neighbouring rules about different
--   subjects apart (measured pair scores between different subjects sit around
--   0.83, verbatim restatements score 1.0). A merge confirmed by the ring still
--   has to carry every member's stated rule, so a narrowed merged row is
--   disputed and the rows stay. Write side rejects values outside 0.5~1.0 with
--   a plain 400; the reader fails closed to the factory value. Saved values
--   take effect on the next extraction, no restart.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.merge-similarity.enabled', 'true', '系统', 'string', 0, '需求点语义去重开关（默认开启）：开启后按标题与验收标准的相似度把同一规则的重复条目送进归并确认；关闭后只合并标题完全相同的条目。保存即生效，无需重启'),
    ('ai.doc.merge-similarity-threshold', '0.90', '系统', 'string', 0, '需求点语义去重相似度阈值（默认 0.90，允许 0.5~1.0）：两条需求点的标题或验收标准相似度达到该值才进入归并候选；阈值越高越保守，1.0 等价于只合并完全一致的内容。保存即生效，无需重启')
ON CONFLICT (config_key) DO NOTHING;
