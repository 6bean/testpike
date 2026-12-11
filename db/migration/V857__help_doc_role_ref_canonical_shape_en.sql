-- Migration: role-reference help chapter teaches the canonical colon grammar
-- on the English track (shape switch continuation, migration V839 precedent).
-- The Chinese chapter rows were switched in V839; the English runtime
-- translation rows kept teaching the legacy dot forms ({{global.key}} /
-- {{RUN.key}}), so the bilingual teaching text drifted apart. The legacy dot
-- grammar stays parseable forever by design; only the teaching literals
-- switch to the canonical shape ({{GLOBAL:key}} / {{RUN:key}}).
-- Idempotent: replace() is a no-op once applied, the WHERE guard skips rows
-- that never carried the legacy wording (same-version replay safety).
UPDATE tp_help_doc
   SET body_md = replace(
         replace(body_md, '{{global.key}}', '{{GLOBAL:key}}'),
         '{{RUN.key}}', '{{RUN:key}}'),
       updated_at = now()
 WHERE domain_code = 'B'
   AND (body_md LIKE '%{{global.key}}%' OR body_md LIKE '%{{RUN.key}}%');
