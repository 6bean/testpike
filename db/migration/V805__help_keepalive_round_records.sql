-- Migration: the login-state help chapter follows two behaviour changes in the
-- keep-alive trail.
--   1) Every keep-alive round now lands one history record (the run list shows the
--      real cadence); the previous wording promised that healthy rounds left no
--      record, which made the schedule look broken.
--   2) A 200 envelope that says the token/session has expired is expiry evidence
--      out of the box (the shipped verdict preset). The chapter lists the preset
--      evidence shapes, so it must name that one too.
-- Replay-safe: string replacement over the stored body, anchored on the exact
-- sentences. A second run finds nothing to replace and writes nothing.
-- Wording carries no task numbers or internal governance terms.

UPDATE tp_help_doc
   SET body_md = replace(
           replace(
               replace(body_md,
                   '状态有变化才留一条记录，可在「进程详情」回看', -- no-cjk-keep: help chapter body text (user-facing business content)
                   '每一轮核验都留一条记录，可在「保活执行历史」回看'), -- no-cjk-keep: help chapter body text (user-facing business content)
               '行内点「进程详情」可回看这一行的历次状态变化（哪一轮、从什么变成什么、目标回了哪类响应）；没有变化的轮次不留记录，不会刷屏。', -- no-cjk-keep: help chapter body text (user-facing business content)
               '行内点「保活执行历史」可回看这一行的每一轮核验（哪一轮、地址、请求方式、响应状态与判定结果）；记录按保留期自动清理，不会无限增长。'), -- no-cjk-keep: help chapter body text (user-facing business content)
           '401、403、被重定向到登录页、或 2xx 但打开的仍是登录页，判已失效', -- no-cjk-keep: help chapter body text (user-facing business content)
           '401、403、被重定向到登录页、2xx 但打开的仍是登录页，或响应正文明确写出令牌/会话已过期（例如「令牌已过期」），判已失效'), -- no-cjk-keep: help chapter body text (user-facing business content)
       updated_at = now()
 WHERE lang = 'zh'
   AND (body_md LIKE '%状态有变化才留一条记录%' -- no-cjk-keep: help chapter body text (user-facing business content)
        OR body_md LIKE '%没有变化的轮次不留记录%'); -- no-cjk-keep: help chapter body text (user-facing business content)

UPDATE tp_help_doc
   SET body_md = replace(
           replace(
               replace(body_md,
                   'writes a record only when the state changes, readable in Process details',
                   'writes one record per round, readable in Keep-alive run history'),
               'Process details on a row replays every state change (which round, from what to what, what class of answer the target returned). Rounds without a change leave no record.',
               'Keep-alive run history on a row replays every round (which round, the address, the request method, the response status and the verdict). Records age out on the retention window instead of growing without bound.'),
           'Keep-alive judges exactly like enrolment: 401, 403, a redirect to the login page, or a 2xx that lands on the login page all mean expired',
           'Keep-alive judges exactly like enrolment: 401, 403, a redirect to the login page, a 2xx that lands on the login page, or a 200 whose body states that the token/session has expired all mean expired'),
       updated_at = now()
 WHERE lang = 'en'
   AND body_md LIKE '%writes a record only when the state changes%';
