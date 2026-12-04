-- Migration: generation-time duplicate guard for test cases.
--
-- Why this file exists:
--   A requirement used to generate a fresh case on every submit, so one
--   requirement point accumulated up to fourteen near-identical cases and
--   reviewers had to fold them by hand. The generation path now refuses a
--   candidate whose scenario kind (main flow / equivalence / counter example /
--   boundary / state combination) is already on record for that requirement,
--   and refuses a candidate that restates an existing case under another kind.
--   Two keys carry it:
--     ai.gen.case-dedup.enabled    on  = check the requirement's cases before
--                                        the model call and refuse repeats
--                                  off = shipped behaviour, every submit
--                                        generates (zero drift)
--     ai.gen.case-dedup-threshold  similarity cut for the cross-kind
--                                  restatement check, allowed 0.5~1.0,
--                                  factory 0.90 (the same measured cut the
--                                  requirement merge ring ships with).
--   A refused generation ends with the existing case number spelled out, so
--   the operator can open that case instead of regenerating blind. Bad
--   threshold values fail closed to 0.90; both rows take effect on the next
--   generation, no restart.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.gen.case-dedup.enabled', 'true', '系统', 'string', 0, '用例生成去重开关（默认开启）：开启后同一需求点已有同类场景用例时不再重复生成，并提示已有用例编号；关闭后每次提交都生成新用例。保存即生效，无需重启'),
    ('ai.gen.case-dedup-threshold', '0.90', '系统', 'string', 0, '用例生成去重相似度阈值（默认 0.90，允许 0.5~1.0）：候选用例与已有用例的标题或期望结果相似度达到该值即判为重复；阈值越高越保守，1.0 等价于只拦完全一致的内容。保存即生效，无需重启')
ON CONFLICT (config_key) DO NOTHING;
