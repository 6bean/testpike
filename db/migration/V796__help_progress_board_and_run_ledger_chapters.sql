-- Migration: two whole-chapter help pages for the next coverage gaps found by
-- the page-help tri-state ledger of 2026-12-02. Domain L only had a chapter
-- about creating plans and domain W only a workbench flow chapter, so the
-- progress-board page (/plans/board) and the project-wide load-run ledger
-- page (/perf/runs) had a domain anchor but no chapter that explains the page
-- a user actually lands on. Both chapters are generated for the zh track and
-- paired with a same-batch en track row, as required by the bilingual help
-- rule; review_status marks them for the management-side review pass.
-- Idempotent by design: the unique key (domain_code, sort_no, lang) plus
-- ON CONFLICT DO NOTHING absorbs a replay with no change.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version, lang, translation_source, review_status) VALUES
('L', '进度看板：计划执行到哪一步、卡在哪一眼看清', $mdz$## 进度看板：这一页能做什么

进度看板回答一个问题：这个项目的测试计划都跑到哪一步了、哪一份出了问题。它把当前项目下所有执行计划的结果汇总成四张统计卡和一张计划表，从「整体一眼看」下钻到「单份计划点进去」，不用逐个打开计划自己数。

- 顶部四张统计卡：计划总数、执行中计划、已完成计划、平均通过率。
- 计划汇总表：计划名称、状态、用例数、通过、失败、执行中、未执行、通过率（横向进度条加百分比）、排期（起止日期）共九个维度。
- 计划名称是链接，点开直达该计划的详情页。
- 筛选带右侧提供列设置（显示/隐藏列、调整顺序、行密度、固定列、恢复默认）和「刷新」按钮。
- 页面只读，不修改任何计划数据；需要调整计划本身请进计划详情页。

## 总体流程

顶栏选定项目 → 落在进度看板 → 扫一眼四张统计卡判断整体进度 → 在表里找通过率条偏红的计划 → 点计划名进入详情页看用例明细 → 处理完回到看板，计划有新动静时表格会自动重读。

## 怎么用（按操作顺序）

1. 先在顶栏选定一个项目，本页按项目切片取数。如果你还没有加入任何项目，页面显示「暂无项目，请先创建项目」；已选项目但一份计划都没有时，显示「还没有测试计划」，并按提示到右上角点「新建计划」。
2. 看顶部四张卡。「计划总数」是表里的计划行数；「执行中计划」统计状态为执行中的计划数；「已完成计划」统计状态为已完成的计划数；「平均通过率」把所有已出结果的计划的通过率取平均，还没有任何计划跑出结果时显示 0.0%。平均通过率按档位变色：80% 及以上绿色、60% 及以上琥珀色、低于 60% 红色。
3. 在表里按「通过率」列找问题计划：进度条 95% 及以上显示绿色、80% 及以上黄色、低于 80% 红色；同一行的「通过」「失败」「执行中」「未执行」四列给出用例级分布，优先处理失败数高或未执行数多的计划。
4. 点「计划名称」链接进入该计划的详情页，查看范围内每条用例的执行与评审情况；处理完用浏览器返回即可回到看板继续看下一份。
5. 列太多挤不下时，点筛选带右侧的列设置：勾选或取消控制每列显示，拖动调整顺序，切换「紧凑」密度一屏看更多行，固定的列可解除固定，「恢复默认」一键还原视图。
6. 想确认数字是否为最新，点「刷新」按钮重新取数；在顶栏切换项目后本页会自动按新项目重新加载，不需要手动刷新。

## 操作背后系统做了什么

- 打开页面时按当前项目向后端请求一份计划进度汇总：每行是一条计划的聚合结果，包含范围内用例总数、通过数、失败数、执行中数、未执行数与通过率，排期列展示该计划的起止日期。
- 四张统计卡是对这份汇总的再聚合：执行中与已完成按计划状态计数；平均通过率只把已经产生通过或失败结果的计划计入，避免大量未执行的计划把平均值虚假拉低。
- 计划相关的写入（执行结果回传、评审提交、计划编辑）落库后，本页面监听到变化会自动静默重读表格，数字不需要人工刷新跟读；取数失败时表格显示为空，稍后点「刷新」即可重试，不会把别人的项目数据混进来。
- 列设置（显示哪些列、顺序、密度、固定）保存在你自己的浏览器偏好里，只影响你的视图，不影响项目其他成员看到的表。
- 页面数据只覆盖顶栏当前选中的项目切片；切换项目即切换取数范围并重新加载。

## 常见问题

- **表是空的，是我的权限问题吗？** 先看顶栏：你还不属于任何项目时，页面提示「暂无项目，请先创建项目」；选定了项目但该项目还没有执行计划时，提示「还没有测试计划」。两种情况都按提示新建即可，不是隐藏的权限报错。
- **平均通过率为什么是 0.0%？** 平均通过率只统计已经跑出通过或失败结果的计划。所有计划都还没执行时没有样本，卡片显示 0.0%；只要有计划开始出结果，这个值就会跟着变化。
- **状态是「已完成」为什么通过率条还是红的？** 「已完成」说的是计划走到了终态，不代表结果质量好。通过率反映该计划范围内用例的通过占比，条子偏红说明失败集中在这一份计划里，点计划名进详情页看具体是哪些用例失败。
- **我刚跑完一轮执行，看板上的数字多久更新？** 执行结果落库后本页会自动重读一次，页面开着一般就能看到新数字；若页面长时间静止，点「刷新」按钮立即重取。$mdz$, 2, '2.44', 'zh', 'ai', 'pending_review'),

('L', 'Progress board: see at a glance how far each plan got and where it stalls', $mde$## Progress board: what you can do here

The progress board answers one question: where does each test plan of this project stand and which one is in trouble. It rolls every execution plan of the current project up into four stat cards and one summary table, so you read the overall state first and drill into a single plan without opening them one by one.

- Four stat cards across the top: Total Plans, Running Plans, Completed Plans and Avg Pass Rate.
- A summary table with nine columns: Plan Name, Status, Cases, Approved, Failed, Running, Not run, Pass Rate (a bar plus the percentage) and Schedule (the start and end dates).
- The plan name is a link straight into that plan's detail page.
- The filter band's trailing slot carries Column settings (show or hide columns, reorder, row density, pinning, reset) and a Refresh button.
- The page is read-only: it never changes a plan; edits belong to the plan detail page.

## Overall workflow

Pick a project in the header → land on the progress board → read the four stat cards → find the rows whose pass-rate bar is red → click the plan name into its detail page → come back; the table re-reads itself when plan data lands.

## How to use it, step by step

1. Choose a project in the header first — this page is sliced per project. If you belong to no project the board shows "No projects yet — create one first"; if the project exists but has no plans it shows "No test plans yet" with a hint pointing at New Plan in the top-right corner.
2. Read the four cards. Total Plans counts the rows in the table; Running Plans counts plans whose status is running; Completed Plans counts the finished ones; Avg Pass Rate averages the pass rate of every plan that already produced results and shows 0.0% while nothing has run. The average card is green at 80% and above, amber at 60% to 80% and red below that.
3. Hunt problems along the Pass Rate column: the bar renders green at 95%+, amber at 80%+ and red below; the Approved, Failed, Running and Not run columns on the same row give the case-level split, so start with rows that carry many failures or many unexecuted cases.
4. Click a Plan Name to open that plan's detail page and inspect case-level execution and review state; use the browser's back control to return to the board and continue with the next plan.
5. When the table feels crowded, open Column settings in the filter band: tick columns on or off, drag them to reorder, switch the density to compact to fit more rows, unpin a fixed column, or hit Reset to restore the default view.
6. Press Refresh to re-pull the numbers on demand; switching the project in the header reloads the page for the new slice automatically, no manual refresh needed.

## What the system does behind each step

- On load the page requests one progress summary for the current project: every row is a plan aggregate carrying its case total, passed, failed, running and not-run counts, the pass rate and the schedule window.
- The four cards re-aggregate that summary in the browser: running and completed count plans by status, and the average pass rate only includes plans that already have a passed or failed result, so a pile of unexecuted plans cannot drag the average down.
- When a plan write lands (execution results, review verdicts, plan edits) the page listens for the change and silently re-reads the table; you normally do not have to refresh. If the fetch fails the table stays empty and Refresh retries later — stale numbers are never disguised as zero and no other project's data leaks into the view.
- Column visibility, order, density and pinning are stored in your own browser preferences; they change only your view, not what teammates see.
- All data covers just the project selected in the header; switching the project switches the slice and reloads.

## Frequently asked questions

- **The table is empty — is that a permission problem?** Check the header first. With no project at all the page says "No projects yet — create one first"; with a project but no plans it says "No test plans yet". Both paths end the same way: create a plan from the New Plan entry. Neither is a hidden permission error.
- **Why does Avg Pass Rate show 0.0%?** The average is taken only over plans that already produced passed or failed results. Before anything executes there is no sample, so the card shows 0.0%; it starts moving as soon as results land.
- **A plan says Completed but its pass-rate bar is red — why?** Completed describes the plan reaching its end state, not good results. The bar reflects how many of the plan's cases passed; a red bar means failures concentrate in that plan, so open it through the name link and look at the failing cases.
- **I just finished an execution run — when do the numbers update?** The board re-reads itself after execution results are persisted, so an open page usually catches up on its own. If it has been sitting idle and you want certainty, press Refresh.$mde$, 2, '2.44', 'en', 'ai', 'pending_review'),

('W', '压测运行台账：项目全部压测运行一张账，场景删除后历史仍留账', $mdz$## 压测运行台账：这一页能做什么

压测运行台账是当前项目全部压测运行的一张总账。只要发起过压测，每一次运行都会登记在这张账上——即使后来把场景删掉了，运行记录依然保留，并按发起当时快照的场景名称展示。要回看某次压测的结果、找基线运行、核对谁在什么时候跑了什么压力，都从这里进。

- 两个筛选下拉：运行状态（运行中、正常完成、已熔断、人工停压）与运行标记（金跑、候选、已作废）。
- 台账列：运行号、场景名称、状态、标记、压力形态、开始时间、结束时间、登记时间，行尾操作列提供「查看详情」。
- 服务端分页，每页可选 10、20 或 50 条；页码、排序和筛选条件都记录在网址里，可以原样分享给同事。
- 本页严格只读：不提供删除或改写运行的入口，一切处置都在运行详情页完成。

## 总体流程

顶栏选定项目 → 台账列出该项目的全部运行 → 用运行状态或运行标记筛选收窄 → 点列头排序 → 点行尾「查看详情」进入运行报告页看曲线与门禁结论 → 返回台账继续翻页回看。

## 怎么用（按操作顺序）

1. 先在顶栏选定项目。没有选定项目时页面提示「在顶栏选择一个项目，这里列出该项目的全部压测运行」。
2. 项目还没有跑过压测时，页面显示「该项目还没有压测运行」，并提示到压测工作台建好场景并发起压测；发起后运行记录会自动出现在这张账上，不用手动刷新。
3. 只想看失败或中断的运行：在左上「运行状态」下拉选「已熔断」或「人工停压」，列表即时收窄，页码回到第一页，底部总数按筛选后的结果统计。
4. 想找回基线那一次运行：在「运行标记」下拉选「金跑」，被标为金跑的运行会单独列出。
5. 点「状态」「标记」「开始时间」「结束时间」「登记时间」这几列的列头可以切换升序或降序，最近发起的运行排到最前面。
6. 点行尾「查看详情」进入该次运行的报告页，查看响应曲线、安全闸逐门明细与最终结论；用浏览器返回回到台账时，页码、排序与筛选都保持原样。
7. 行多看不清时，用列设置收起不关心的列或切换紧凑密度；想强制重读最新状态，点筛选带右侧的「刷新」按钮。

## 操作背后系统做了什么

- 每一页数据都向服务端取：按当前项目分页查询运行记录，筛选、排序与总数都在数据库侧完成，运行积累得再多也不会把浏览器拖慢。
- 「场景名称」列来自服务端的只读注记字段：场景还在时显示实时名称，场景已删除时回落为发起时刻快照里的名字，保证历史账对得上人眼记得的现场。
- 排序走服务端白名单：仅状态、标记、开始时间、结束时间、登记时间五列可排，其余列不提供排序按钮，避免对任意列做全表扫描拖慢查询。
- 页码、每页条数、排序列与方向、两个筛选条件都会写进地址栏的查询参数：刷新、后退或把链接发给同事，打开的都是同一个视图。
- 一次新的压测发起落库后，本页监听事件并自动重读当前列表；加载失败会给出明确的错误提示，重新进入页面或点「刷新」即可恢复，不会静默显示半截账。
- 「压力形态」列展示发起时刻的速率模型与目标（例如「RAMP · 1200 RPS」），取自运行登记的压力快照，事后修改场景不会改写这里的历史值。

## 常见问题

- **场景都删了，为什么这条运行还在账上？** 这是刻意设计：台账与场景解耦，运行记录、报告与趋势数据按发起时刻的快照保留，历史结论不会因为删除场景而消失。
- **「金跑」「候选」「已作废」是什么意思？** 它们是给单次运行挂的管理标记：金跑表示被选作基线的运行，候选表示有资格升级为基线的运行，已作废表示不再参与对比。标记跟着运行记录走，在筛选下拉和行内都能看到。
- **开始时间为什么显示「—」？** 还没有真正开始的运行、或早期登记时缺少该时间的运行会显示破折号，不代表数据被隐藏；这类行可以按「登记时间」排序回看。
- **能把某一次的运行报告直接发给同事吗？** 可以。点「查看详情」打开运行报告页后，复制浏览器地址栏里的链接发出去即可；同事打开后看到同一份报告，前提是他在这个项目的可见范围内。$mdz$, 2, '2.57', 'zh', 'ai', 'pending_review'),

('W', 'Load-run ledger: every load run of the project in one account, history survives scenario deletion', $mde$## Load-run ledger: what you can do here

The ledger is one account of every load test run in the current project. Any run that was ever launched stays here — even after its scenario is deleted, the run keeps its record and is shown under the scenario name captured at launch time. Come here to look a past run up, find the baseline run, or check who ran what pressure shape when.

- Two filter dropdowns: Run status (Running, Completed, Breaker tripped, Manually stopped) and Run mark (Golden, Candidate, Void).
- Columns: Run #, Scenario, Status, Mark, Pressure shape, Started, Finished, Registered, plus an Open detail action at the row end.
- Server-side paging with 10, 20 or 50 rows per page; page, sort and filters all ride the URL, so the exact view can be shared as a link.
- Strictly read-only: there is no delete or edit door on this page; every action belongs to the run detail page.

## Overall workflow

Pick a project in the header → the ledger lists every run of that project → narrow with the status or mark filter → sort by a column header → click Open detail on a row to reach the run report (curves and gate conclusions) → come back and keep paging.

## How to use it, step by step

1. Choose a project in the header first; until then the page says "Pick a project in the header — this table lists every load run of that project".
2. If nothing has been run yet you see "No load runs in this project yet" with a hint to build a scenario in the perf workbench and launch it; new runs then appear on this account automatically, without a manual refresh.
3. To see only failed or interrupted runs, open Run status and pick Breaker tripped or Manually stopped — the list narrows immediately, the page resets to the first page and the footer total counts the filtered set.
4. To find the baseline run, open Run mark and pick Golden; the runs carrying that mark are listed on their own.
5. Click a sortable header (Status, Mark, Started, Finished, Registered) to flip between ascending and descending order, so the newest runs come to the front.
6. Click Open detail at the row end to read that run's response curves, the gate-by-gate checklist and the final conclusion; when you navigate back, the ledger restores the same page, sort and filters.
7. When the table feels cramped, use Column settings to hide uninteresting columns or switch to compact density, and press Refresh to re-pull the current state at any time.

## What the system does behind each step

- Every page of rows is fetched from the server: runs of the current project are queried with paging, filtering, sorting and totals done in the database, so the account stays fast however many runs accumulate.
- The Scenario column comes from a server-annotated read field: it shows the live scenario name while the scenario exists and falls back to the name snapshotted at launch once the scenario is deleted, so history still matches what people remember.
- Sorting is server-side and whitelisted to status, mark and the three time columns; other columns offer no sort, which avoids full-table scans on arbitrary fields.
- Page number, page size, sort column and direction, both filters and the project segment are serialized into the URL query — reloading, navigating back or opening a shared link restores exactly this view.
- When a new run is launched the page listens for the event and re-reads the current list automatically; a failed load raises a clear error message, and re-entering the page or pressing Refresh recovers — a half-populated table is never shown silently.
- Pressure shape renders the launch snapshot — model and target, for example "RAMP · 1200 RPS" — taken when the run was registered, so editing the scenario afterwards cannot rewrite history here.

## Frequently asked questions

- **The scenario is deleted — why does the run still show?** On purpose: the ledger is decoupled from scenarios, and each run keeps its launch snapshot, so reports and trend history never vanish together with the scenario.
- **What do Golden, Candidate and Void mean?** They are management marks attached to a single run: Golden is the run chosen as the baseline, Candidate may be promoted to one, Void is excluded from comparisons. The mark rides the run record and is visible both in the filter dropdown and on the row.
- **Started shows an em dash on some rows — is data hidden?** Runs that never actually began, or early records without that timestamp, show a dash; sort by Registered to read those rows in order.
- **Can I send one run's report to a colleague?** Yes: open it with Open detail and copy the address-bar link. The colleague sees the same report as long as the run is visible within their project scope.$mde$, 2, '2.57', 'en', 'ai', 'pending_review')
ON CONFLICT (domain_code, sort_no, lang) DO NOTHING;
