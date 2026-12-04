-- Migration: page-level bilingual help chapter for the cost center (/cost),
-- the last uncovered high-frequency page in the E domain (the existing E
-- chapter explains model integration; the cost board and the merged token
-- calibration tab had no chapter describing the page a user lands on).
-- Both zh and en rows ship in the same batch with the same version, as the
-- bilingual help rule requires; review_status marks them for the management
-- review pass.
-- Idempotent by design: the unique key (domain_code, sort_no, lang) plus
-- ON CONFLICT DO NOTHING absorbs a replay with no change.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh
-- (regeneration belongs to the main chain as the single writer).

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version, lang, translation_source, review_status) VALUES
('E', '成本中心：钱花在哪、超预算怎么熔断与恢复、估算偏差怎么核对', $mdz$## 成本中心：这一页能做什么

这一页回答三个业务问题：大模型的钱花在了哪些项目、哪些模型、哪些人和哪些天（成本看板页签的 Top10 与明细表）；这个月的花费离预算还有多远，超了会发生什么、怎么临时恢复（预算水位、预警横幅、熔断与管理员临时恢复）；系统估算的 Token 用量和供应商返回的真实用量差多少（Token 校准页签的偏差账）。本页按顶栏所选项目切片；「成本看板」对所有人开放，「Token 校准」只对持有系统配置权限的角色显示，无权限直接带 ?tab=calibration 进来会诚实落回成本看板，不会白屏。

## 总体流程

顶栏选定项目 → 进「成本中心」读「本月成本 / 上月总计 / 本月预算」三块账 → 想看钱花在哪，看「按项目 / 按模型 / 按发起人 Top10」与「按日明细」 → 想看谁在消耗，看「按会话归因」的轮次与 Token 列 → 预算不合适时点「编辑预算」调「月度预算（元）」与「预警水位（%）」 → 花费到预警水位出黄条、到 100% 熔断出红条，管理员在红条点「临时恢复」给一个 ≤72 小时窗口 → 切换「Token 校准」页签按模型/供应商/链路核对估算与真值的偏差。

## 怎么用（按操作顺序）

1. 先在顶栏选定项目，本页按项目取数；顶栏还没有项目时「编辑预算」按钮是灰的，先加入或创建一个项目再回来。
2. 成本看板顶部先读三块账：「本月成本」（旁边标注调用次数）、「上月总计」与「本月预算」——预算可能显示「不限额」或「跟随全局默认」，这两种都是合法状态，不是没配置。
3. 看钱花在哪：「按项目 Top10」「按模型 Top10」「按发起人 Top10」三张表和「按日明细」是同一笔账的不同切法，每行给出「成本(元)」与「调用次数」；列太多挤不下时用筛选带右侧的列设置做显示/隐藏或切「紧凑」密度，这只改变你自己看到的视图。
4. 查单个会话的消耗：「按会话归因」表给出「轮次」「本月 Token」「终身累计 Token」。页面已提示口径：本月消耗是按该会话当月消息账逐轮重算，终身累计是会话账本原值，两个数不相等（会话跨月时）属正常漂移，不是账错。
5. 调整预算点「编辑预算」：在「覆写项目预算」弹窗里填「月度预算（元）」（填 0 = 不限额）与「预警水位（%）」（1~100），保存成功提示「预算已保存」；失败时提示会点名去检查预算表单内的金额与周期取值，改完重试。
6. 处理预算告警：花费达到预警水位时顶部出黄色横幅（达到 100% 熔断时出红色横幅）。红横幅写明 AI 生成已熔断——系统管理员可点横幅里的「临时恢复」，在「熔断临时恢复（管理员）」弹窗填「恢复理由」（必填，≤500 字）与「恢复时限（h）」（1~72），点「确认恢复」；到期未续会自动重熔，不用人工收场，操作会进审计。
7. 核对估算偏差（需系统配置权限）：切到「Token 校准」页签，选近 7 天 / 近 30 天 / 近 90 天，可按「模型」「供应商」「链路」（提取/生成、摘要/归并）过滤；表里对比「均估算」「均真值」「平均偏差」「P95 偏差」与「样本数」「最近采样」，点一行打开「采样明细」逐条看「估算」「真值」「偏差率」「缓存命中」「耗时」。
8. 校准账的空态与标记：带「mock（不计生产校准）」标记的供应商不参与生产口径；空表时页面提示「暂无 usage 采样（新调用完成后自动出现；观测面异步写，保留 180 天）」——采样是异步落账的，稍后重进本页即可。

## 操作背后系统做了什么

- 成本数字由服务端从大模型调用账聚合，口径与报表中心注册表同源；看板上的四张表是同一份聚合结果的不同投影，前端不做二次重算，所以页面上的钱与报表对得上。
- 预算与预警水位是按项目覆写的配置：不覆写时跟随平台全局默认值。花费达到预警水位会发站内信，且按日去重——同一项目一天内反复超线不会重复打扰；达到 100% 时服务端的生成入口拒绝启动新的 AI 生成（熔断），历史数据、查看与报表不受影响。
- 「临时恢复」是管理员限时动作：恢复窗口只放行窗口期内的 AI 生成，上限 72 小时，时间一到自动重熔，无需任何收尾操作；恢复理由与时限原样写入审计账，可在「审计日志」页复查。
- Token 校准的采样由观测面异步写入：每次大模型调用返回后，把请求侧的估算用量与供应商响应里的真实用量成对落库（附偏差率、缓存命中、耗时），保留 180 天后自动清理；mock 供应商的样本会带上显式标记并被生产校准口径排除，估算偏差账不会被测试流量污染。

## 常见问题

- **为什么看不到「Token 校准」页签？** 该页签需要系统配置权限，未授权时隐藏是设计行为，不是页面坏了；成本看板的数据本身人人可看。手工带 ?tab=calibration 地址进来也会被带回成本看板而不是白屏。
- **「本月 Token」和「终身累计 Token」为什么对不上？** 本月消耗按该会话当月消息账逐轮重算，终身累计取会话账本原值；会话跨月时两个数天然不同，页面提示已写明这一口径。
- **预算显示「不限额」或「跟随全局默认」是不是没配好？** 不是。填 0 就是不限额；保持与全局默认一致时显示「跟随全局默认」，两种都是合法状态，只是预警横幅在不限额预算下不会出现。
- **熔断之后会发生什么，怎么继续用？** 新的 AI 生成会在入口被拒绝并提示原因，历史数据照常可查。继续使用的正规路径是把「月度预算（元）」调大或等下月账期滚动；急用时由系统管理员点「临时恢复」设一个 ≤72 小时的窗口，到期自动重熔。
- **点「编辑预算」为什么是灰的？** 本页按项目取数，顶栏没有当前项目时预算没有写入对象；先在顶栏选定项目再回来。$mdz$, 2, '2.59', 'zh', 'ai', 'pending_review'),
('E', 'Cost center: where the spend went, how an over-budget break works, and how estimates compare to true usage', $mde$## Cost center: what you can do here

This page answers three business questions: where the large-model budget went, by project, model, person and day (the Cost board tab); how close this month's spend is to the budget, what happens when it is exceeded and how to recover temporarily (budget gauge, warning banners, the circuit break and the administrator's temporary recovery); and how far the system's token estimates drift from the usage the provider actually reported (the Token calibration tab). The page is sliced by the project chosen in the top bar. The Cost board tab is open to everyone; the Token calibration tab is shown only to roles holding the system-configuration permission, and a direct ?tab=calibration link without that permission honestly falls back to the board instead of a blank page.

## Overall workflow

Pick a project in the top bar -> open Cost center and read the three figures (This month cost / Last month total / This month budget) -> to see where money went, read the Top10 tables by project / model / initiator and the per-day detail -> to see who is consuming, read the turns and token columns of the per-session attribution table -> when the budget is wrong, press Edit budget and set Monthly budget (yuan) and Alert threshold (%) -> when spend reaches the alert level a yellow banner appears and at 100% a red one announces the break; an administrator presses Temporary recovery in the banner and grants a window of at most 72 hours -> switch to the Token calibration tab to compare estimates against true usage by model, provider and chain.

## How to use it, step by step

1. Select a project in the top bar first; the page reads per project. With no project yet, the Edit budget button is disabled - join or create a project in the top bar and come back.
2. Read the three headline figures: This month cost (with the call count beside it), Last month total and This month budget. The budget may show Unlimited or Follow global default - both are legitimate states, not missing configuration.
3. To see where the money went, read the Top10 by project, Top10 by model and Top10 by initiator tables plus the per-day detail: they are different cuts of one ledger, each row giving Cost (yuan) and Calls. If columns crowd the screen, use the column settings at the right of the filter bar to hide columns or switch to compact density; that only changes your own view.
4. For a single session's consumption, the per-session attribution table gives Turns, This-month tokens and Lifetime tokens. The page states the rule: the monthly figure is recomputed from that session's message ledger for the current month, while the lifetime figure is the raw ledger value, so the two differing (when a session spans months) is normal drift, not a broken account.
5. To adjust the budget press Edit budget: in the Override project budget dialog fill Monthly budget (yuan) (0 means unlimited) and Alert threshold (%) (1-100). Success confirms with Budget saved; on failure the message names the amount and period fields to check, then retry.
6. Handle budget alerts: a yellow banner appears at the alert threshold; at 100% a red banner states AI generation is broken. A system administrator can press Temporary recovery in the banner, fill the recovery reason (required, up to 500 characters) and the recovery limit in hours (1-72) in the administrator dialog, then press Confirm recovery. An unrenewed window re-breaks automatically with no manual cleanup, and the action goes into the audit trail.
7. To check estimate drift (needs the system-configuration permission): open the Token calibration tab, pick the last 7 / 30 / 90 days, filter by model, provider or chain (extract, summary); compare Avg estimate, Avg true usage, Avg deviation, P95 deviation, Samples and Last seen, then click a row to open the sample detail and inspect each call's estimate, true usage, deviation rate, cache hit and latency.
8. Empty state and mock marking: providers tagged mock (excluded from production calibration) never join the production baseline; an empty table says there are no usage samples yet - they appear automatically after new calls finish because the observation face writes asynchronously, and samples are kept for 180 days.

## What the system does behind each step

- Cost figures are aggregated server-side from the large-model call ledger, the same source the report-center registry uses; the four board tables are projections of one aggregation and the front end never recomputes money, so the page and the reports always agree.
- Budget and alert threshold are per-project overrides: unmodified projects follow the platform default. Reaching the alert threshold sends an in-site notice deduplicated per day, so one project crossing the line repeatedly within a day is not nagging; reaching 100% makes the server-side generation entry refuse to start new AI runs (the break), while historical data and reports stay intact.
- Temporary recovery is an administrator-only, time-boxed action: the window admits AI generation only inside itself, is capped at 72 hours, and re-breaks automatically when it expires; the stated reason and limit are written verbatim into the audit trail and can be reviewed on the Audit logs page.
- Calibration samples are written asynchronously by the observation face: after each provider response the request-side estimate and the returned true usage are stored as one pair (with deviation rate, cache hit and latency), kept for 180 days and then aged out; mock-provider samples carry an explicit marker and are excluded, so the deviation ledger is never polluted by test traffic.

## Frequently asked questions

- **Why can't I see the Token calibration tab?** It requires the system-configuration permission; hiding it without that permission is by design, not a broken page. The cost board itself is open to everyone, and a hand-typed ?tab=calibration link falls back to the board instead of a blank screen.
- **Why don't This-month tokens and Lifetime tokens match?** The monthly figure is recomputed from the session's message ledger for the current month while the lifetime figure is the raw ledger value; for sessions spanning months the two naturally differ, exactly as the on-page hint states.
- **Is Unlimited or Follow global default a misconfiguration?** No. Entering 0 means unlimited, and keeping the platform default shows Follow global default; both are legitimate states - the alert banner simply never fires while the budget is unlimited.
- **What happens once the budget is broken, and how do I continue?** New AI generation is refused at the entry with a stated reason; historical data stays readable. The regular paths are raising Monthly budget (yuan) or waiting for the next month's window; in an emergency an administrator grants a recovery window of at most 72 hours that re-breaks on expiry.
- **Why is the Edit budget button grey?** The page is project-scoped, and with no current project the budget has nowhere to be written. Pick a project in the top bar first, then return.$mde$, 2, '2.59', 'en', 'ai', 'pending_review')
ON CONFLICT (domain_code, sort_no, lang) DO NOTHING;
