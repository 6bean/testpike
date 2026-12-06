-- Data-side retirement of the reserved reference head {{PACK:...}} (industry pack).
-- The head never had a resolver or a server-side assembly consumer; the feature
-- was never opened. Every statement below is conditional: replay on an
-- already-clean database rewrites zero rows (same-version upgrade idempotence).
-- Executable script rows are preserved; only the dead placeholder key is dropped.

-- 1) Stored action scripts: drop the dead env.PACK placeholder key.
UPDATE tp_script
   SET action_json = jsonb_set(action_json, '{env}', (action_json -> 'env') - 'PACK')
 WHERE action_json IS NOT NULL
   AND jsonb_typeof(action_json -> 'env') = 'object'
   AND (action_json -> 'env') ? 'PACK';

-- 2) Generation prompt templates: the env example teaches ENV/DATA only.
UPDATE tp_prompt_template
   SET content = replace(replace(content,
         '"PACK":"<行业包>",', ''),           -- no-cjk-keep: seeded business literal (retired teaching placeholder)
         ',"PACK":"<行业包>"', '')            -- no-cjk-keep: seeded business literal (key-order variant)
 WHERE content LIKE '%"PACK":"<行业包>"%';    -- no-cjk-keep: idempotency anchor literal

-- 3) Official skill templates: the structure rule teaches two env keys now.
UPDATE tp_skill
   SET body = replace(body,
         'env（ENV/PACK 三键缺一不可）',       -- no-cjk-keep: seeded business literal (retired teaching phrase)
         'env（ENV/DATA 两键缺一不可）')       -- no-cjk-keep: replacement business literal (user-facing chapter body)
 WHERE body LIKE '%env（ENV/PACK 三键缺一不可）%'; -- no-cjk-keep: idempotency anchor literal

-- 4) Help chapters: the reserved-word sentence drops to six namespace words and
--    the B11 wording drops the retired namespace. Covers every seed generation.
UPDATE tp_help_doc
   SET body_md = replace(replace(replace(replace(body_md,
         'ENV、DATA、PACK、VAR、SESSION、RUN、global',      -- no-cjk-keep: seeded reserved-word sentence anchor
         'ENV、DATA、VAR、SESSION、RUN、global'),           -- no-cjk-keep: replacement business literal (six-word set)
         '这七个词是引用语法的关键字', '这六个词是引用语法的关键字'), -- no-cjk-keep: idempotency anchor / replacement literals
         '这七个是引用语法的关键字', '这六个是引用语法的关键字'),     -- no-cjk-keep: idempotency anchor / replacement literals
         '（ENV/DATA/PACK 命名空间）', '（ENV/DATA 命名空间）'),      -- no-cjk-keep: idempotency anchor / replacement literals
       updated_at = now()
 WHERE body_md LIKE '%PACK%';

-- 5) Audit anchor: the knowledge-corpus weighting key kb.reweight-spec keeps its
--    PACK_KNOWLEDGE enum on purpose (corpus family of a different domain, not a
--    reference-namespace token). No statement here touches tp_sys_config.
