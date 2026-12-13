-- The ai.gen.prototype-conformance gate key was retired by V888; the generation
-- help chapter must stop describing it. Three settings remain (top-cards,
-- max-rows, max-chars). The replacements are guarded by LIKE on the pre-edit
-- wording, so the replay is idempotent and touches nothing once converged.
UPDATE tp_help_doc
SET body_md = replace(replace(body_md,
    '相关四个参数在「系统设置 → 配置管理」搜索 ai.gen.prototype-conformance 可见：enabled（默认开；关闭后不再产出该类原料与用例，保存后立即生效）、top-cards', -- no-cjk-keep: zh help corpus, exact pre-retirement wording
    '相关三个参数在「系统设置 → 配置管理」搜索 ai.gen.prototype-conformance 可见：top-cards'), -- no-cjk-keep: zh help corpus, post-retirement wording
    'Four settings control the feature - search ai.gen.prototype-conformance in System Settings -> Config Management: enabled (on by default; turning it off stops producing the material block and these cases, effective immediately on save), top-cards',
    'Three settings control the feature - search ai.gen.prototype-conformance in System Settings -> Config Management: top-cards'),
    updated_at = CURRENT_TIMESTAMP
WHERE body_md LIKE '%ai.gen.prototype-conformance%'
  AND (body_md LIKE '%enabled（默认开%' OR body_md LIKE '%enabled (on by default%'); -- no-cjk-keep: zh guard matches the pre-retirement wording
