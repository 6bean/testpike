-- Migration V763: the defect library page gains its own help chapter (zh + en-us
-- twin row in the same file). Until now the /defects leaf had no anchor and the
-- drawer fell back to the first chapter of its domain, which talks about the
-- import-and-defect operating loop rather than this page. The new chapter covers
-- the page end to end, including the retest closure loop (launch a retest batch,
-- reuse the in-flight plan, record a three-state conclusion, read the history).
-- Idempotent: ON CONFLICT (domain_code, sort_no, lang) DO NOTHING keeps a second
-- application a no-op.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, lang, version)
VALUES ('J', '缺陷库：从提单到复测闭环', $v763z$## 这一页能做什么
缺陷库回答「这轮测试发现的问题都跟到哪一步了」。页面把每个缺陷记成一条账：严重级、状态、报告人、处理人、关联的用例与批次，都在列表与详情抽屉里对着看。它解决的是「缺陷散落在聊天记录和表格里，修完没人记得回头验」这件事——一个缺陷从被提出来、被指派、被修复，到最后复测通过关闭，全程在同一处留痕，任何一步都不靠口头交接。
详情抽屉里的复测区是这一页最常用的部分：确认缺陷已经改好后，点「发起复测」，系统会按缺陷关联的用例自动组一个复测批次去跑，跑出来的结论再回填到这里。历次复测的结论按时间倒序排成一条时间线，每一轮是「仍可复现」「已修复」还是「无法确认」，以及当时的说明、证据和被测版本号，都能逐条回看。这样「这个缺陷验过几次、每次结果如何、最后是谁确认关掉的」就是一条完整的线，而不是只在聊天里的一句话。
页面还包括：按状态与严重级筛选、关键字搜索、批量指派、状态流转（关闭与重开必须写原因）、关联用例的双向跳转，以及从缺陷直接跳到它所在批次的执行现场。

## 总体流程
动线：执行失败或被人工发现 → 登记缺陷（可自动建单） → 指派与修复 → 发起复测批次 → 读取复测结论 → 已修复推进状态直至关闭（仍未通过则继续修复重测）。
- 登记：批次执行里失败的用例可以一键转成缺陷，也可以手工新建；缺陷与用例双向关联，从任一侧都能跳到另一侧。
- 修复：缺陷流转到处理中后由处理人修，页面记下每一次状态流转与原因。
- 复测：确认改好后点「发起复测」，系统按缺陷关联用例组批次去真实执行，不在页面里点一下就算验过。
- 结论：批次跑完回到本页选结论——仍可复现就继续修，已修复则系统把状态推进到关闭，无法确认则原样留痕不动状态。
- 回看：历次结论排成时间线，任何时候都能翻到最早的记录。

## 怎么用（按操作顺序）
1. **找到要看的缺陷**：进入「结果与缺陷 → 缺陷库」，用筛选带的条件下拉按状态、严重级过滤，或者在搜索框里输入标题关键字。列表按更新时间倒序，每条显示标题、严重级、状态、报告人、处理人与关联用例数。
2. **打开详情抽屉**：点任意一行标题，右侧抽屉展开，上半部分是缺陷正文、关联用例列表、状态流转记录与操作按钮；下半部分是复测区，没有复测过的缺陷在这里显示「还没有复测记录」。
3. **发起复测**：点复测区的「发起复测」。系统按该缺陷关联的用例组一个复测批次去执行，并在区里显示批次号与批次状态；批次名是可以点的链接，点开直接跳到「执行计划」页对应的计划。已经关闭的缺陷不能发起复测，按钮会置灰并在悬停提示里指出先把缺陷重新打开再复测。
4. **重复点击不会多开批次**：前一次复测批次还在排队或执行中时，再点一次「发起复测」不会新建第二个批次，页面直接复用同一份计划并提示当前批次仍在进行，避免同一缺陷被并发验两遍。
5. **等批次跑完再录结论**：批次跑到终态后回到抽屉，点「记录复测结论」打开结论弹窗。三态单选：「仍可复现」「已修复」「无法确认」。选「已修复」必须填写结论说明，系统会据此把缺陷推进到已关闭；选另外两态只留记录、不改状态。弹窗里还可以填证据（截图链接或文字）与本次的被测版本号。
6. **回看历次结论**：复测区的时间线默认展示最近 5 条，更早的结论点「展开更早的记录」继续加载，每次多展示 20 条，不会把整段历史一次铺满抽屉。
7. **回到批次现场**：怀疑结论与执行记录对不上时，点批次名链接跳到计划页，看那一批的用例明细与执行日志，再回来说结论。
8. **关闭或重开**：确认修复到位后走状态流转把缺陷关闭，关闭必须写原因；后来发现没修干净时在同一处重开，同样要写原因，两步都会进流转记录。

## 操作背后系统做了什么
- 复测批次不是凭空造的表：它在服务端走的是「回归演练计划」这一条既有的批次装配链，缺陷只作为来源之一，用例集取自该缺陷关联的用例，执行环境取项目默认环境。所以复测批次的执行、进度、结果和普通计划完全一致，不会出现两套执行口径。
- 在途复用是按批次真实状态判的：系统读这个缺陷挂着的计划当前状态，只要还在排队、执行中或收尾中就直接复用并返回同一个计划号；判断依据是计划状态本身，不是「有没有填过批次号」这种表面字段。
- 「已修复」才推状态：只有选「已修复」时系统才调用缺陷状态流转逐跳推进到已关闭，另外两态只追加一条结论记录、不动状态、不动版本号，避免结论口径与状态机打架。
- 历次结论有上限：每条结论带提交时刻、提交人、结论、说明、证据与版本号，保留最近 50 条，更早的按时间从尾部裁剪；时间线本身按页加载，不会一次取全量。
- 写入有并发保护：提交结论时带当前缺陷版本号，两人同时提交时后到的一笔会收到版本冲突提示而不是静默覆盖，重新打开详情后再提交即可。
- 状态流转只走白名单：新建、处理中、已修复、验证中、已关闭、重新打开六个状态之间允许的跳转是服务端写死的一张表，页面上的按钮只是这张表的外显，绕不过去。
- 权限按项目边界判：发起复测与提交结论需要缺陷写权限，查看详情与时间线需要视图权限；跨项目访问会被拒绝并给出原因，不会返回别人的缺陷。
- 批次链接指向计划页的真实记录：批次名来自计划号，点开是按 id 深链，落到计划页对应行，不存在只在文案里写着却打不开的入口。

## 常见问题
- **「发起复测」按钮为什么是灰的？**——缺陷已经关闭时不开放复测。先在上半部分的状态操作里把缺陷重新打开并写明原因，按钮即可用；按钮悬停提示也会指出这一步。
- **点了发起复测，批次号没变，是没生效吗？**——前一个批次还在排队或执行中，系统复用了同一份计划，这是有意的：同一缺陷不并发验两遍。区域里会显示当前批次状态，等它跑完再录结论即可。
- **结论提交报版本冲突怎么办？**——说明在你打开抽屉期间别人也提交了结论或改了状态。关掉弹窗重新打开详情，页面会取到最新版本号，再选一次结论提交即可。
- **选了「已修复」为什么还要求填说明？**——「已修复」会把缺陷推进到关闭，是这条账的终态动作，所以必须留下判断依据；「仍可复现」与「无法确认」不改状态，说明可留空。
- **时间线里为什么只看到最近几条？**——默认只展开最近 5 条，点「展开更早的记录」继续往下加载，每次多 20 条；更早超过 50 条的历史在服务端按上限裁剪，属于设计内的保留范围。
- **批次链接点开是空的？**——链接按计划号深链到计划页；打不开多半是这个计划已被清理或你当前项目与它不同。先确认顶栏选中的项目，再回本页核对批次号。
- **缺陷还没关联用例，能发起复测吗？**——不能，复测批次要靠关联用例组出来。先在详情里把失败用例关联进来，再发起复测。
$v763z$, 2, 'zh', '3.00'),
('J', 'Defect library: from filing to retest closure', $v763e$## What you can do on this page
The defect library answers one question: where does every problem found in this test cycle stand right now. Each defect is one ledger line — severity, status, reporter, assignee, linked cases and linked batches — readable in the list and in the side drawer. It exists because the alternative is defects living in chat logs and spreadsheets, with nobody remembering to come back and verify the fix. One defect travels from being filed, through assignment and repair, to a verified retest and closure, all in the same place.
The retest section in the detail drawer is the busiest part of the page. Once you believe a defect is fixed, click "Start retest": the system assembles a retest batch from the cases linked to that defect and runs it for real, then you record the conclusion back here. Past conclusions stack into a timeline, each one stating whether the issue was still reproducible, fixed, or could not be confirmed, together with the note, the evidence and the build number of that round. How many times a defect was retested, what each round concluded and who finally closed it becomes one readable line instead of a sentence in a chat thread.
The page also carries status and severity filters, keyword search, bulk assignment, state transitions (closing and reopening require a reason), two-way links to cases, and a jump from a defect straight to the batch that exercised it.

## Overall workflow
Workflow: a case fails in a batch or a person spots a problem -> file a defect (auto-filing can do it) -> assign and repair -> start a retest batch -> record the conclusion -> a fixed verdict advances the state until closure (a still-reproducible verdict loops back to repair).
- Filing: a failed case in a batch can be turned into a defect in one click, or you create one by hand; defects and cases stay linked both ways.
- Repair: once the defect moves to in progress, the assignee fixes it; every transition and its reason stays on record.
- Retest: click "Start retest" and the system assembles a batch from the linked cases and runs it for real — a click on this page never counts as a verification.
- Verdict: when the batch finishes, choose the conclusion — still reproducible sends it back to repair, fixed advances the state toward closure, cannot confirm leaves the state untouched but keeps the record.
- Review: every past verdict forms the timeline, reachable at any time.

## How to use it (step by step)
1. **Find the defect**: open "Results and defects -> Defect library" and narrow with the status and severity dropdowns in the filter bar, or type a title keyword into the search box. The list is sorted by last update and shows title, severity, status, reporter, assignee and the number of linked cases.
2. **Open the detail drawer**: click a row title and the drawer slides in. The upper half carries the defect body, linked cases, the transition log and the action buttons; the lower half is the retest section, which reads "No retest record yet" until the first round.
3. **Start a retest**: click "Start retest" in the retest section. The system assembles a retest batch from this defect's linked cases and runs it, then shows the batch number and status in the section. The batch name is a link that opens the matching plan on the "Execution plans" page.
4. **Clicking twice will not open a second batch**: while the previous retest batch is still queued or running, the button reuses the same plan and tells you the batch is in flight, so one defect is never verified twice at the same time.
5. **Record the conclusion once the batch finishes**: click "Record retest conclusion" to open the dialog. Pick one of three verdicts: still reproducible, fixed, cannot confirm. Picking fixed requires a conclusion note and advances the defect to closed; the other two verdicts only append a record and change no state. You may also attach evidence (a screenshot link or text) and the build number tested.
6. **Read the history**: the timeline shows the five most recent conclusions by default; click "Show earlier records" to load more, twenty at a time, so a long history never floods the drawer.
7. **Go back to the batch**: when a verdict looks inconsistent with the execution record, click the batch link to open the plan page, inspect the case detail and run log of that batch, then come back and record the conclusion.
8. **Close or reopen**: close the defect through the state transition when the fix holds; every closure needs a reason. If it turns out the fix was incomplete, reopen it in the same place, also with a reason, and both steps land in the transition log.

## What the system does behind each step
- A retest batch is not a new kind of object: on the server it goes through the existing regression rehearsal plan assembly chain, with the defect as one of the sources. The case set comes from the defect's linked cases and the environment from the project default. Execution, progress and results therefore behave exactly like any other plan — there is no second execution path.
- In-flight reuse is judged on the batch's real state: the system reads the plan currently attached to the defect and, as long as it is queued, running or finishing, reuses it and returns the same plan id. The test is the plan state itself, not whether some field happens to be filled in.
- Only a fixed verdict advances the state: the transition chain is invoked only when fixed is chosen, walking the defect to closed; the other two verdicts just append a record without touching the state or the version, so verdicts and the state machine never disagree.
- The history is bounded: each record carries the submission time, the submitter, the verdict, the note, the evidence and the build number, and the most recent fifty are kept, with older ones trimmed from the tail. The timeline itself loads page by page rather than pulling everything at once.
- Writes are concurrency guarded: a conclusion submission carries the current defect version, so a second submission that arrives late gets an explicit version conflict instead of silently overwriting; reopen the drawer to pick up the new version and submit again.
- Transitions follow a whitelist: the allowed moves between the six states (new, in progress, fixed, verifying, closed, reopened) are a table fixed on the server; the buttons on the page are only its surface and cannot bypass it.
- Access is judged per project: starting a retest and recording a conclusion need write permission on the defect, reading the drawer and the timeline needs view permission; a cross-project request is refused with a stated reason rather than returning someone else's defect.
- The batch link points at a real record: the batch name is built from the plan id and deep-links to that row on the plan page, so no entry is ever shown that cannot be opened.

## Frequently asked questions
- **Why is the "Start retest" button greyed out?** A closed defect cannot be retested. Reopen it first from the state actions in the upper half, with a reason, and the button becomes available; its hover hint names that step.
- **The batch number did not change after clicking the button — did anything happen?** The previous batch is still queued or running and the system reused the same plan on purpose, so a defect is never verified twice concurrently. The section shows the current batch status; record the conclusion once it reaches a final state.
- **What does a version conflict on the conclusion mean?** Someone else recorded a verdict or changed the state while your drawer was open. Close the dialog, reopen the detail to pick up the latest version, and submit the verdict again.
- **Why does a fixed verdict require a note?** Fixed moves the defect to closed, which is the final action of this ledger line, so the reasoning must be on record; the other two verdicts change no state and accept an empty note.
- **Why do I only see a few rows in the timeline?** The five most recent are expanded by default and "Show earlier records" loads more, twenty per click; history beyond fifty records is trimmed on the server as designed.
- **The batch link opens an empty page?** The link deep-links by plan id; if it opens nothing, the plan was most likely cleaned up or belongs to a different project. Check the project selected in the top bar first, then compare the batch number here.
- **Can I retest a defect that has no linked cases yet?** No — a retest batch is assembled from linked cases. Link the failing cases in the detail first, then start the retest.
$v763e$, 2, 'en-us', '3.00')
ON CONFLICT (domain_code, sort_no, lang) DO NOTHING;

UPDATE tp_sys_config SET config_value = '3.00' WHERE config_key = 'help.doc-version';
