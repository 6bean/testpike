-- Role-reference help chapter teaches the canonical colon grammar (shape
-- switch, frontend surface): GLOBAL:key / RUN:key are the forms new artifacts
-- produce. The legacy dot grammar (global./RUN.) stays parseable forever by
-- design; only the teaching text switches to the canonical shape.
-- Idempotent: replace() is a no-op once applied, the WHERE guard skips rows
-- that never carried the legacy wording (same-version replay safety).
UPDATE tp_help_doc
   SET body_md = replace(
         replace(body_md, '{{global.键}}', '{{GLOBAL:键}}'), -- no-cjk-keep: help chapter grammar literals (user-facing business content)
         '{{RUN.键}}', '{{RUN:键}}'),                        -- no-cjk-keep: help chapter grammar literals (user-facing business content)
       updated_at = now()
 WHERE domain_code = 'B'
   AND (body_md LIKE '%{{global.键}}%' OR body_md LIKE '%{{RUN.键}}%'); -- no-cjk-keep: idempotency anchor literals
