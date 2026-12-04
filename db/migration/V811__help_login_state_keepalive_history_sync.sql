-- Keep-alive run history chapter (domain X, chapter 93): the English track still
-- said "only rounds whose status changes leave a record", which contradicts the
-- runner contract (every plain round writes exactly one frame to the event
-- ledger, kind login-state-keepalive). The Chinese track was corrected earlier;
-- this migration brings the translated track back in step and bumps the shared
-- version pair so both sides carry the same number.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(replace(replace(body_md,
        $q$→ a record is left only when the status changes, and can be reviewed in "Process Details" →$q$,
        $q$→ every round leaves one record, reviewable in "Keep-alive run history" →$q$),
        $q$Click "Process Details" in the row to review this row's historical status changes (which round, from what to what, what type of response the target returned); rounds with no change leave no record and do not flood the screen.$q$,
        $q$Click "Keep-alive run history" in the row to review each round of verification for this row (which round, the URL, the request method, the response status and the verdict).$q$),
        $q$Only rounds where status changes leave a record; normal rounds leave zero trace.$q$,
        $q$Every round leaves one record, including normal rounds.$q$),
    version = '3.06',
    updated_at = now()
WHERE lang = 'en'
  AND domain_code = 'X'
  AND sort_no = 93
  AND position('Click "Process Details" in the row to review this row''s historical status changes' in body_md) > 0;

-- The Chinese track carried the same contradiction; the sentence is replaced so
-- the chapter stops telling users that plain rounds leave no trace.
UPDATE tp_help_doc
SET body_md = replace(body_md,
        $q$只有状态发生变化的轮次才留一条记录，正常轮次零留痕。$q$, -- no-cjk-keep: help chapter body text (user-facing business content)
        $q$每一轮核验都留一条记录，正常轮次同样留痕。$q$), -- no-cjk-keep: help chapter body text (user-facing business content)
    version = '3.06',
    updated_at = now()
WHERE lang = 'zh'
  AND domain_code = 'X'
  AND sort_no = 93
  AND position('只有状态发生变化的轮次才留一条记录' in body_md) > 0; -- no-cjk-keep: idempotency marker is the sentence being replaced
