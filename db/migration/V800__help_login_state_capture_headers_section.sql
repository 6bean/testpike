-- Migration: the login-state ledger help chapter learns that a capture can drag
-- credential request headers along, and gains its English twin so the touched
-- chapter ships both language tracks together.
--
-- Touch points (Chinese track, append shape): the capture step now explains
-- that a capture records the credential request headers next to the session
-- cookies (values stay encrypted), that silent browsing cannot observe the
-- headers a site actually sends so an older row has to be captured again, and
-- how the candidate rows / confirmation card read the three material kinds
-- (request header / cookie / local storage). Two FAQ entries cover re-capture
-- not adding a row and why an old row still shows cookies only.
--
-- The English twin is inserted whole (the chapter had no English row yet) and
-- mirrors the same content, including the keep-alive verb and body template
-- already described by the Chinese track. Replay-safe: the append is guarded
-- by NOT LIKE and the insert upserts on (domain_code, sort_no, lang).
-- Wording carries no task numbers, table names or internal governance terms.
UPDATE tp_help_doc
   SET body_md = body_md || '

## 采集时一起带走请求头（一次登录，多把钥匙）

有的系统把身份放在 Cookie 里，有的把令牌放在请求头（例如 Authorization: Bearer …），有的两者都用。想让回放连请求头一起带上，采集这一步就要把头一起抓进条目：

- 走一次「采集」通道重新采集：在你自己的浏览器里正常登录后，平台会把会话 Cookie 与凭据类请求头（Authorization 等，值加密入保险箱）一起列为候选行。
- 页面打开着、只是静默浏览不会产生请求头条目：被动观测看得见浏览器里的会话存储，看不见站点实际发出的请求头，所以老条目里没有头是正常的，重新采一次即可。
- 候选行与确认卡片上会标出每行的类别——「请求头」「Cookie」「本地存储」：勾选哪行就授权哪行入册；同一次采集里同名的头只留一条（取最新值），不会出现两行同名互相覆盖。

回放时按采集件原样全带：执行与「立即测试」把 Cookie 行与请求头条目一起装配进请求，页面尾流以「请求头（共 N 项）」列出名字与打码后的值；Authorization 的「Bearer 」前缀原样保留，平台不改写也不补写。明文只在服务端解密装配，页面与过程记录里一律看不到。

- **重新采集会不会多出一行账本？**——不会：同名重新采集是覆盖更新那一行，入册行数不变，已有引用也不受影响。
- **为什么采集后还是只有 Cookie、没有请求头？**——那是旧版本采的条目：旧采集件只记 Cookie 与本地存储，用当前版本再采一次，请求头就会随候选行一起出现。', version = '2.42', updated_at = NOW()
 WHERE domain_code = 'Z' AND title = '登录态账本：一次登录，处处复用'
   AND body_md NOT LIKE '%采集时一起带走请求头%';

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version, lang, translation_source, review_status) VALUES
('Z', 'Login-state ledger: sign in once, reuse everywhere', $mde$## What you can do on this page
The login-state ledger turns "an identity that is already signed in" into a reusable asset. You sign in to the system under test in your own browser, including human-only steps such as a CAPTCHA, a QR scan or a single-sign-on hop; the platform then captures the resulting session (a token, a Cookie set, a whole browser snapshot or the credential request headers the site sends) as one ledger row. API test sets, UI case runs and monitor login probes all reference that row by name, so nobody has to sign in with an account and password again. Status, remaining lifetime and whether the row can be replayed on an executor are visible at a glance. For identities that expire when left idle, each row can also turn on keep-alive: the system verifies the target on your chosen interval, refreshes the status light, and pauses itself with a stated reason when the identity expires or the target stays unreachable.

## Overall workflow
The whole path runs: open the capture wizard and declare the allowed origins → sign in to the system under test in your own browser → the platform rules the sign-in successful and lists candidate session rows → tick the rows and confirm to enrol → the system sends one verification request from the executor network location → the status light settles (valid / expiring / expired / cannot replay) → sets, cases and probes reference the row by name.
- The capture phase only reads the origins you declared; nothing outside that list is read, and your account password never passes through the platform.
- The verification phase keeps two facts apart: "valid in your browser" and "replayable from the executor"; each light states its own fact.
- The keep-alive phase adds one automatic path: open Keep-alive on a row and set the target and interval → the system probes the target before saving → verifies on schedule and refreshes the result → writes a record only when the state changes, readable in Process details → a judged expiry also flips the status light and pauses keep-alive, while repeated unreachability pauses keep-alive only and leaves the light alone.

## How to use it, step by step
1. **Capture a login state**: press Capture login state and follow the prompt to start from your own browser; sign in to the system under test normally. When the platform rules the sign-in successful it lists the candidate session data; tick and confirm to enrol. Only the origins you declared are read.
2. **Pick the material form**: the wizard recommends one for the target's authentication. Single-sign-on systems prefer the whole browser snapshot (it keeps the silent re-authentication chain); targets that truly consume an access token take the token form; a browser that only exposes a session cookie takes the Cookie set form.
3. **Bring the request headers along**: a capture also records the credential request headers the site sent (for example the Authorization bearer line) next to the cookies; their values are encrypted into the vault like every other secret. Silent browsing on an open page observes no request headers at all, so a row captured by an older version shows cookies and local storage only — capture it again with the current version.
4. **Read the kind label**: each candidate row and each confirmation row states what a tick authorises — request header, Cookie or local storage. Only ticked rows are enrolled, and a header name appears at most once per capture (the newest value wins).
5. **Renew or disable**: a login state is consumable. Re-capturing under the same name updates that row rather than appending a new one; several accounts of one role become separate rows with separate names. After you disable a row, tasks that reference it are refused at the pre-run check with a stated reason.
6. **Watch the status lights**: four states stay apart — valid with remaining lifetime, expiring, expired with a named reason, and captured but not replayable from the executor (suspect IP or device binding).
7. **Turn on keep-alive**: press Keep-alive on a row, switch it on, and fill the address to verify (it must be protected by the login check, such as a profile endpoint) and the interval (5 to 1440 whole minutes; blank means the global default of 10). An address that opens without credentials, or one that is currently unreachable, is not saved and the window states why.
8. **Choose the request verb and body**: the same window offers GET, POST and PUT. Keep GET for read-only probes; pick POST or PUT when the target requires it, then fill the body template the way Test now accepts it. GET sends no body and the template is disabled with the reason shown; write vault placeholders as the reference-key form, and the server substitutes the real value at send time.
9. **Replay the keep-alive history**: Process details on a row replays every state change (which round, from what to what, what class of answer the target returned). Rounds without a change leave no record. When the retention window has passed, opening the history explains where the retention parameter lives.

## What the system does behind each step
- Every captured secret is encrypted and held in the vault: the page shows only the reference key, origins, expiry and status light. On consumption the server resolves and injects the value; the browser never receives it and cannot carry it away.
- Captured credential request headers are replayed verbatim, including any scheme prefix such as Bearer, and ride in the same assembly as the Cookie line — one implementation shared by Test now and case execution, so what tests green on the page is what runs.
- Enrolment immediately fires one verification request from the executor network location. A row that is valid in your browser but invalid from the executor is marked "cannot replay" with a way forward (capture from the executor window, or register an exemption statement).
- Before a batch run the system pre-checks every login state that batch needs; any required row that has gone invalid refuses the whole batch and names the row and where to renew it, instead of letting dozens of cases burn time on a login page.
- When a login state is consumed and the target answers with an authentication failure (401 or 403), the system writes the invalid state back at once, so the next pre-check and the status light agree without manual reconciliation.
- The keep-alive scheduler wakes every minute and handles only due rows: a row is due at last check plus its interval, rows are jittered against each other, and one round verifies at most 50 rows (adjustable between 1 and 500). The master switch is on by default; the global interval, the per-round cap and the failure streak limit are managed in System settings and take effect on save without a restart.
- Keep-alive judges exactly like enrolment: 401, 403, a redirect to the login page, or a 2xx that lands on the login page all mean expired — the status light flips and that row's keep-alive pauses with the reason on the row. Connection timeouts and unreachable targets count as unreachable, not expired: the light stays put, the next round backs off up to four times the interval, and the rows pause after the default six consecutive failures; re-enabling clears the counter.
- Keep-alive sends with the verb chosen on the row: GET carries no body, POST and PUT assemble the body template with the default JSON content type, and reference keys are resolved server-side just before sending. An illegal verb or an unresolvable reference key stops that round with the reason and a way to fix it, never a silent no-op.
- Non-idempotent verbs (POST and PUT) are treated as resending the same request each round, so the interval floor is 30 minutes; a shorter setting is refused on save and the window states the side effect. GET rows are not bound by that floor.
- Three explicit boundaries in this version: a target that rotates its own session is still verified against the enrolled value (re-capture to pick up the new one); keep-alive never signs in again (no password filling, no CAPTCHA handling); and keep-alive does not assert business content — the target accepting the identity is enough.

## Frequently asked questions
- **Why can the platform not pass a CAPTCHA for me?** The platform implements no CAPTCHA recognition or bypass; its only move is reusing a login identity the server already issued. The durable fix for a CAPTCHA-protected environment is to disable it in the test environment, or use a fixed universal code or a whitelisted account, and register an exemption statement on this page for review.
- **My token works in my browser but the executor run fails. Why?** Some systems bind the session to an IP address or device fingerprint, so carrying it to another machine is invalid. The enrolment verification marks the row "cannot replay"; capture once from the executor window, or try another material form as the wizard suggests.
- **How do I capture a single-sign-on target?** Anchor the success judgement on the post-redirect address, declare both the target domain and the identity provider domain in the origin list, and follow the wizard's recommendation (snapshot first, to keep the silent re-authentication chain). Verification always hits the protected target address, never the identity provider.
- **What happens when "keep-alive paused itself"?** Read the reason on the row: when the target is unreachable the identity itself has not changed — confirm the target is up, reopen Keep-alive, check the address and interval, then save and the counter clears. When the identity is judged expired the status light has flipped too; capture the row again.
- **Why was my address refused for keep-alive?** Two in-design cases: an address that opens without any credentials would only ever report "always fine", so it is not saved — use a truly protected address; and a target that is currently unreachable waits until it is up.
- **How short should the interval be?** Shorter intervals notice changes sooner but hit the target more often. When sessions live hours to days, the default ten minutes is enough; frequency-sensitive targets can be set to hours per row.
- **Why does POST or PUT need at least 30 minutes?** Each round resends the same operation, and a short interval would repeat side effects such as duplicate submits or double charges. Thirty minutes is the anti-misuse floor, adjustable in System settings, and it applies above that floor once the target is known to be repeatable.
- **Does re-capturing add another ledger row?** No: re-capturing under the same name updates that row in place, so the row count and existing references stay as they were.
- **Why does my row still show cookies only, without request headers?** That row was captured by an older version, which recorded cookies and local storage only. Capture it once with the current version and the credential request headers appear among the candidates.$mde$, 8, '2.42', 'en', 'ai', 'pending_review')
ON CONFLICT (domain_code, sort_no, lang) DO UPDATE
   SET title = EXCLUDED.title, body_md = EXCLUDED.body_md,
       version = EXCLUDED.version, updated_at = NOW();
