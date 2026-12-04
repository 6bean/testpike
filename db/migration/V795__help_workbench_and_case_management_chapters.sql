-- Migration: two whole-chapter help pages for the coverage gaps found by the
-- page-help tri-state ledger of 2026-12-02. Domain O kept only a shortcuts
-- chapter and domain C only a review-efficiency chapter, so the workbench
-- (first screen after login) and the case-management list page had a domain
-- anchor but no chapter that actually explains the page. Both chapters are
-- generated for the zh track and paired with a same-batch en track row, as
-- required by the bilingual help rule; review_status marks them for the
-- management-side review pass. Idempotent by design: the unique key
-- (domain_code, sort_no, lang) absorbs a replay with no change.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version, lang, translation_source, review_status) VALUES
('O', '工作台：待办、我的项目与最近活动', $mdz$## 工作台：这一页能做什么

工作台是登录后的第一屏，回答「我今天该先做什么」。它把散在各个页面里需要关注的事情集中成三个待办数字、一张项目清单和一条动态时间线，每一个数字都可以直接点进去处理，不用自己去各页面翻找。

- 待办三张卡：「我的待评审」（谁在等我判定）、「执行中任务」（现在有多少用例在跑）、「未关闭缺陷」（失败结果有多少还没有闭环）。
- 「我的项目」表：我参与的项目、每个项目的用例数和项目代码，一键进入项目工作区。
- 「系统动态」：我最近做过和系统最近发生的事，按时间排列。
- 「快速开始」区：「新建项目」「管理用例」「待评审队列」三个直达入口。
- 「快速旅程」卡：给第一次使用的人准备的六条一键旅程，从上传文档生成用例到跑通执行、预约设备，点卡片直达并可用进度条看到走到哪一步。

## 总体流程

登录 → 落在工作台 → 看三张待办卡的数字 → 点卡上的提示链接直达对应页面处理 → 在「我的项目」表进入要干活的项目 → 处理完回到工作台，「系统动态」里能看到刚才的动作已经记下。

## 怎么用（按操作顺序）

1. 登录后查看页面顶部「我的待评审」卡。数字旁出现「超时 N」说明有 N 条评审已经超出建议时限，优先处理；「另有 N 条未分配待评审」说明这些条目还没有指派评审人，建议先认领再判定。
2. 点「点击去评审 →」直接跳到评审工作台，列表会带着这些待办项；处理完这张卡的数字随之下降，没有待办时显示「暂无待审，保持零积压」。
3. 看「执行中任务」卡。数字大于零时点「点击查看执行进度 →」跳到执行中心看每个任务的实时状态；空闲时显示「当前空闲，无执行中任务」。
4. 看「未关闭缺陷」卡。有未闭环结果时点「存在未闭环缺陷，建议尽快处理 →」跳到缺陷列表逐条处理；全部闭环时显示「缺陷全部闭环」。
5. 在「我的项目」表找到自己的项目，看「用例数」列了解体量，点行尾「进入项目」切换到该项目的工作区；表里还没有项目时点页面顶部的「新建项目」。
6. 右侧「系统动态」展示最近的生成、评审、执行等事件；显示「暂无动态」说明当前可见范围内还没有记录，先做一步操作再回来看。
7. 第一次使用可以沿「快速旅程」卡从上到下点：每条旅程都会把你带到对应页面并按步骤引导，完成一条后卡片标记「已完成」，可随时回来继续下一条。

## 背后的处理逻辑

- 三张待办卡的数字只统计当前账号可见的项目范围，别人项目里与你无关的待办不会混进来；切换顶栏项目后，页面会按新范围重新取数。
- 「超时」按评审进入待审状态后经过的时长与建议时限比较得出；「未分配」单独计数，是为了让你区分「等我判定」和「还没人认领」这两类不同的堵点。
- 「执行中任务」读取执行队列里处于运行状态的任务数，不做缓存滞留：卡片加载时会实时取一次，离开再回会重新取。
- 「我的项目」按你的成员身份过滤，显示的是你参与的项目及其用例总数；项目代码用于对接外部系统时引用。
- 「系统动态」来自操作事件记录，只保留近期条目；「快速旅程」的完成状态按你在各步是否真的产出过记录来点亮，不是点了卡片就算完成。
- 数字加载期间卡片显示加载态；若后台暂时不可达，页面保留上一次成功取到的数字并提示刷新，不会把失败伪装成零。

## 常见问题

- **为什么工作台的数字和我点进页面看到的列表对不上？** 工作台取的是加载那一刻的快照，列表页每次打开都会实时查询；中间如果有人完成了评审或任务跑完了，数字就会滞后一步，刷新工作台即可对齐。
- **「超时 N」的超时是怎么定义的？** 指该条用例进入待评审后停留的时间超过了建议处理时限，时限由系统配置统一管理；超时只是提醒排序，不影响你正常通过或驳回。
- **我是新来的，「我的项目」表是空的怎么办？** 说明你还没有被加入任何项目；点「新建项目」自己建一个，或请项目管理员把你加进已有项目后刷新本页。
- **不想看到「快速旅程」卡可以吗？** 六条旅程按完成情况自然收纳，全部完成或跳过后卡片不再占据首屏；也可以点「我先自己逛逛」直接开始自由使用，之后随时从顶部回到旅程页。$mdz$, 2, '2.44', 'zh', 'ai', 'pending_review'),

('O', 'Workbench: to-dos, my projects and recent activity', $mde$## Workbench: what you can do here

The workbench is the first screen after login and answers one question: what should I handle first today. It gathers everything that needs your attention into three to-do counters, one project list and one activity timeline, and every counter is a clickable shortcut into the page where you actually fix it.

- Three to-do cards: My pending reviews (who waits for your judgement), Running tasks (how many cases execute right now) and Open defects (failed results not yet closed).
- My projects: the projects you belong to, the case count of each one and its code, with a one-click jump into the project workspace.
- System activity: what you and the platform did recently, newest first.
- Quick start: direct entries for New project, Manage cases and the review queue.
- Guided journeys: six one-click journeys for first-time users, from uploading a document to generating cases, running an execution and reserving a device; each card carries a progress bar showing how far you got.

## Overall workflow

Log in → land on the workbench → read the three to-do counters → click the action link on a card to jump straight to the page that handles it → enter a project from My projects → come back and see your actions recorded in System activity.

## How to use it, step by step

1. Look at the My pending reviews card at the top. An Overdue N badge means N reviews already passed the suggested handling time and deserve priority; a N unassigned note means those items have no reviewer yet, so claim them before judging.
2. Click Go to review → to land on the review workbench with exactly those items in front of you. The counter drops as you clear them; with nothing waiting the card reads No reviews pending, backlog stays at zero.
3. Check the Running tasks card. When it is above zero, click View execution progress → to open the execution centre and watch each task live; when idle it says Currently idle, nothing is running.
4. Check the Open defects card. If failures are still open, click the card hint to jump to the defect list and close them one by one; when everything is closed the card confirms all defects are closed.
5. Find your project in the My projects table, read its case count, then click Enter project at the row end to switch the whole workspace to it. If the table is still empty, click New project at the top of the page.
6. The System activity rail on the right shows recent generation, review and execution events. A No activity yet line simply means nothing has happened inside your visible scope yet — do one step and come back.
7. First time around, work through the guided journey cards top to bottom: each card drops you into the matching page with the steps prepared, and marks itself Done once the real output exists, so you can resume any time.

## What the system does behind each step

- Every counter counts only inside the projects your account can see, so other teams' backlogs never pollute your numbers; switching the project in the top bar re-fetches the whole screen for the new slice.
- Overdue compares how long a case has sat in the pending-review state against the suggested handling limit; unassigned items are counted separately on purpose, because waiting-for-you and waiting-for-a-claimant are two different blockages.
- Running tasks reads the execution queue live at load time instead of serving a cached figure; leaving and returning re-queries it.
- My projects filters by your membership and shows each project's total case count; the code column is the identifier you quote when integrating with external systems.
- System activity comes from the operation event log and keeps only recent entries. A journey lights up as done only when the underlying output actually exists, not when you merely opened the card.
- While numbers load the cards show their loading state; if the back end is briefly unreachable the page keeps the last successfully fetched numbers and asks you to refresh rather than pretending the answer is zero.

## Frequently asked questions

- **Why do the workbench numbers disagree with the list I see after clicking in?** The workbench is a snapshot taken when it loaded, while every list page queries live on open. If somebody finished a review or a task ended in between, refresh the workbench and both sides align.
- **What exactly counts as overdue?** A case that has stayed in the pending-review state longer than the suggested handling time, which is managed centrally in the system settings. The badge only changes your reading order; it never blocks approving or rejecting.
- **My projects table is empty — is that a bug?** No, it means you have not joined any project yet. Create one with New project, or ask an administrator to add you to an existing project and then refresh this page.
- **Can I get the guided journeys out of the way?** The six cards fold away naturally as you complete or skip them, and the overlay offers an option to explore on your own; you can always return to the journeys from the top of the workbench.$mde$, 2, '2.44', 'en', 'ai', 'pending_review'),

('C', '用例管理：查询、维护、评审与版本', $mdz$## 用例管理：这一页能做什么

「用例管理」是所有测试用例的统一工作台。一页之内完成查、改、审、归四类动作：按条件把成千上万条用例筛到你眼前，逐条或批量维护内容，用快评模式快速判定评审结论，把选好的用例归入回归集安排执行。页面顶部有两个页签：「用例列表」管理单条用例，「回归集」维护整组要反复执行的用例集合（旧的用例集地址会自动跳到这里的回归集页签，收藏不失效）。

- 筛选与搜索：状态、优先级、置信度、阶段、属性、证据等级、标签、负责人八个条件加上关键词，组合出你要的那一小撮用例。
- 内容来源：「新建」手工录入、「AI 生成用例」从需求点批量产出、「导入」从文件批量进库。
- 评审动作：逐条在详情页判定，或开「快评模式」用键盘连审。
- 整理动作：「自动分配」把待评审摊给成员，「回收站」找回误删用例，行尾进详情编辑步骤、脚本与版本。

## 总体流程

选定顶栏项目 → 在「用例列表」页签用条件筛出目标用例 → 点开详情核对步骤与预期 → 内容有问题就地编辑或重新生成 → 提交评审（快评模式键盘连审或逐条判定）→ 通过的用例挂进「回归集」页签的集合 → 交给执行计划跑。

## 怎么用（按操作顺序）

1. 先确认顶栏选中的项目是对的：本页列表只展示当前项目切片，换项目后列表、筛选候选值都会跟着换。
2. 在「用例列表」页签用筛选条缩小范围：状态（如「草稿」「待评审」）、优先级、置信度、阶段、属性、证据等级、标签、负责人（可选「未分配」「我」或具体成员）可以任意叠加，再配关键词搜索；清空条件即回到全量分页列表。
3. 要补新用例时三选一：点「新建」手工填标题、前置条件、步骤与预期；点「AI 生成用例」从需求点发起批量生成，进度实时显示 x/N；点「导入」从标准文件批量进库，不合规的行会被拒绝并提示具体原因。
4. 评审积压多时点「快评模式」进入连审：J/K 上下换行，Enter 通过，R 标记需修改，X 拒绝，S 跳过当前条，B 打开批量操作，Esc 退出模式；每一行的判定都当场写库，退出后列表状态立即更新。
5. 想让待评审摊派得更均匀时用「自动分配」，按规则把未分配的评审条目分给成员，分配结果在列表的负责人列可见。
6. 删错了不用找管理员：点「回收站」打开侧栏，找到刚删的用例点恢复即可回到列表；筛选条尾部的「导出」把当前筛选结果存成文件，「列设置」按你的习惯增减列。
7. 任何一条用例点行尾进入详情页，步骤、脚本、版本三个维度都在这里维护；改过一次内容就产生一个新版本，随时可回看历史版本差异。

## 背后的处理逻辑

- 列表请求走真实的服务链路并按服务端分页取数，每次翻页、换筛选都重新查询，所以你看到的永远是库里的最新状态，而不是本地缓存的旧账。
- 八个筛选条件全部按字段值精确匹配，关键词只在你选定的范围内找，条件之间是「并且」关系，不会出现选了 A 却混进 B 的意外。
- 用例的评审状态是一台状态机：草稿提交后进入待评审，通过、需修改、拒绝都会留谁在什么时间判的记录；快评模式只是把同一条状态机的操作压到键盘上，判定结果与逐条评审完全一致。
- 每次内容编辑都会生成版本快照，版本之间可对比；删除是软删除，回收站保留期内可恢复，恢复后历史版本一并带回。
- 「AI 生成用例」按需求点逐条走生成通道，失败项单独标记，只重试失败的那部分，已成功的不会重复生成。
- 自动分配按当前积压量在成员间摊平，不会把同一个需求点的两条用例塞给同一个人评审。

## 常见问题

- **筛完一条都不剩，是数据丢了吗？** 先检查是不是条件叠加太窄（尤其置信度、证据等级这类不常用的条件），再确认顶栏项目；清空全部条件回到列表首页即可看到全量。
- **改完用例想退回上一版怎么办？** 进详情页的版本页签，找到改动前的版本查看内容差异，按页面上的恢复入口回退；历史版本不会因为你继续编辑而消失。
- **快评模式和评审工作台有什么区别？** 判定逻辑完全相同，快评模式省掉逐条打开详情的动作，适合积压多、内容短的连审场景；拿不准的用例仍建议进详情页看完整步骤再下结论。
- **导入失败怎么办？** 提示会点名是哪一行、哪个字段、超出什么限制，按提示修改那份文件再传一次；已经入库成功的行不会重复导入。$mdz$, 2, '2.44', 'zh', 'ai', 'pending_review'),

('C', 'Case management: search, maintenance, review and versions', $mde$## Case management: what you can do here

The case-management page is the single workbench for every test case. Four kinds of work happen inside one page — find, edit, judge and organise: filter thousands of cases down to the handful you need, maintain them one by one or in bulk, decide review verdicts fast with the keyboard review mode, and group winners into regression suites for repeated execution. The page has two tabs at the top: the cases tab manages individual cases, the suites tab maintains the named sets you run again and again (the old suite URL lands on this tab automatically, so bookmarks keep working).

- Filter and search: status, priority, confidence, phase, facet, evidence grade, tags and assignee, plus a keyword box — stack any combination to isolate exactly the rows you want.
- Bring cases in: create one by hand, generate from requirement points with AI, or import a batch from a file.
- Review: decide case by case in the detail page, or run the keyboard review mode over the backlog.
- Organise: auto-assign spreads pending reviews across members, the recycle bin brings back deleted cases, and each row opens the detail page for steps, scripts and versions.

## Overall workflow

Pick the project in the top bar → narrow down rows with filters on the cases tab → open a case and check its steps and expectations → fix content by editing or regenerating → send it to review (keyboard mode for volume, detail page for care) → attach accepted cases to a set on the suites tab → hand the set to an execution plan.

## How to use it, step by step

1. Make sure the top bar points at the right project first: this list shows only the current project slice, and both the rows and the filter candidate values follow the switch.
2. Use the filter bar on the cases tab to narrow the list: status (Draft, Pending review…), priority, confidence, phase, facet, evidence grade, tags and assignee (Unassigned, Me or a member) stack freely, and a keyword box searches within them; clearing everything returns you to the full paginated list.
3. Add cases with whichever fits: New for a hand-written title, precondition, steps and expectation; AI generate turns requirement points into cases in bulk with a live x/N progress line; Import brings a file in batch, refusing non-conforming rows and saying exactly what failed.
4. When the review backlog is big, start the quick review mode: J/K move between rows, Enter approves, R marks needs changes, X rejects, S skips the current row, B opens bulk actions, Esc leaves the mode. Each verdict is written to the database at once, so the list is already correct when you exit.
5. Spread the load with Auto assign: pending reviews with no reviewer are distributed across members by the current queue depth, and the result shows in the assignee column.
6. Deleted something by mistake? Open the Recycle bin and restore — the case comes back with its history. The tail of the filter bar holds Export (current filter result to a file) and Column settings (your column layout).
7. Open any row to enter the detail page, where steps, scripts and versions all live; every content change produces a new version you can diff against its predecessors.

## What the system does behind each step

- Every list request walks the real service chain and paginates on the server, so you always see the current database state rather than a stale local cache.
- All eight filters match field values exactly and combine as AND; the keyword box only searches inside what you already narrowed, so selecting A never mixes B in.
- The review state is a state machine: submitting from draft enters pending review, and approve, needs changes or reject each record who decided when. Quick review is only a keyboard skin over the same machine — results are identical to page-by-page review.
- Each content edit snapshots a version and versions can be diffed; deleting is soft, and a case inside the retention window is restored together with its whole version history.
- AI generation runs per requirement point through the same channel as single generation, marks failures individually and retries only the failed items, so nothing is generated twice.
- Auto assign balances the queue across members and never routes two cases from the same requirement point to the same reviewer.

## Frequently asked questions

- **The filter returns nothing — did my data vanish?** Check first whether you stacked too many conditions (confidence and evidence grade are the usual culprits), then the top-bar project. Clearing all filters and returning to the first page shows the full list again.
- **I edited a case and want the previous version back.** Open the versions tab in the detail page, diff against the version before your change and use the restore entry on the page; older versions survive further edits.
- **How is quick review different from the review workbench?** The verdict logic is identical; quick review removes the open-and-close cycle so you can clear a large backlog of short cases. Anything you are unsure about still deserves the full detail page.
- **My import was refused — now what?** The message names the row, the field and the limit it broke; fix the file and upload again. Rows that already got in are never duplicated by the retry.$mde$, 2, '2.44', 'en', 'ai', 'pending_review')
ON CONFLICT (domain_code, sort_no, lang) DO NOTHING;
