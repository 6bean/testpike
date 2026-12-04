-- Migration: two page-level bilingual help chapters closing the last two
-- coverage gaps found by the page-help tri-state ledger of 2026-12-02.
-- Domain P only carried a recycle-bin/batch-export concept chapter and domain
-- M only a change-history concept chapter, so the delete-approval page
-- (/delete-requests) and the audit-log page (/audit-logs) had a domain anchor
-- but no chapter explaining the page a user actually lands on. Both chapters
-- are generated for the zh track and paired with a same-batch en track row,
-- as required by the bilingual help rule; review_status marks them for the
-- management-side review pass.
-- Idempotent by design: the unique key (domain_code, sort_no, lang) plus
-- ON CONFLICT DO NOTHING absorbs a replay with no change.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh
-- (regeneration belongs to the main chain as the single writer).

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version, lang, translation_source, review_status) VALUES
('P', '删除审批：外部 Agent 发起的用例删除，在这里批准或拒绝', $mdz$## 删除审批：这一页能做什么

删除审批处理的是危险操作的留痕确认：外部 Agent 通过 MCP 的 delete_case 工具发起测试用例删除时，系统不会直接删任何数据，而是先在这里挂出一条待审批的申请；只有管理员或该项目的负责人点了「批准」，删除才真正生效。误删因此有了第二次机会——批准也只是把用例软删进回收站，30 天内还能还原。

- 台账列：目标（类型标签加用例编号与名称）、申请理由、状态、拒绝原因、提交时间、处理时间。
- 状态筛选下拉：全部状态、待审批、已批准、已拒绝；默认停在「待审批」，正对着 approver 每天要处理的队列。
- 批准与拒绝只对管理员和项目负责人开放；其他成员能看到账，但行里显示的是「等待审批人处理」或「已处理」。
- 本页按顶栏所选项目切片，只出现当前项目的申请。

## 总体流程

外部 Agent 经 delete_case 工具发起申请 → 申请以待审批落账 → 审批人从侧栏进本页 → 状态选「待审批」点「查询」 → 对照「目标」「申请理由」判断 → 点该行「批准」（软删进回收站）或「拒绝」（填原因并通知申请人） → 台账即时更新，申请人收到站内通知。

## 怎么用（按操作顺序）

1. 先在顶栏选定项目，本页按项目取数。顶栏还没有任何项目时，页面显示「还没有参与的项目」，先加入或创建项目再回来。
2. 状态筛选默认就是「待审批」，直接点「查询」加载待处理队列；想回看历史结果，切换成「已批准」「已拒绝」或「全部状态」再点一次「查询」。
3. 判断前先读两列：「目标」给出用例类型标签与编号名称，「申请理由」是发起方写的删除原因。想核实用例内容本身，记下编号到「测试用例」页搜出来看过，再回本页处理。
4. 点「批准」时弹窗会写明后果：批准后「目标」将被软删并进入回收站（30 天内可还原）。确认后成功提示「已批准，目标已软删进回收站」，行状态变为「已批准」；后悔了就进「测试用例」页打开「回收站」，30 天内可以还原。
5. 点「拒绝」必须先填拒绝原因（必填，会随通知发给申请人），例如「该用例仍在追溯链上，请保留」。提交成功提示「已拒绝，申请人将收到通知」，目标用例原样不动，你填的原因会显示在「拒绝原因」列。
6. 多人共管一个项目时，你手上的行可能已被他人处理：页面提示「删除申请已被他人处理」，点顶部「查询」重读最新状态即可，不用退出页面。
7. 列太多挤不下时，点筛选带右侧的列设置做显示/隐藏、调顺序、切「紧凑」密度；视图保存在你个人偏好里，不影响其他成员看到的表。

## 操作背后系统做了什么

- 申请由平台 MCP 的 delete_case 工具创建：外部 Agent 调用时服务端只落一条申请记录（申请人、目标用例、理由），状态为待审批，用例本体零改动。
- 处理权限在服务端判定：只有平台管理员或当前项目的负责人能批准/拒绝，其他人调用处理接口会被直接拒绝，前端的按钮隐藏只是同步表现。
- 「批准」分两步落库：先按乐观并发把申请状态从待审批推进到已批准（若此行已被他人处理，更新影响零行，返回「删除申请已被他人处理」的冲突提示），再把目标用例软删——打删除标记进回收站，不是物理清除；同时写一条状态流转审计，并向申请人推送站内通知。
- 「拒绝」同样走状态机并强制带原因，原因回显在台账的「拒绝原因」列；目标用例不受任何影响，申请人收到含原因的站内通知。
- 表头排序（目标、状态、提交时间、处理时间）是服务端对当前筛选条件下的全量数据排序，不是只重排已加载的一页；「申请理由」「拒绝原因」两列是自由文本，有意不提供排序。
- 若目标用例已在回收站，新的重复申请会被直接拒绝并点名去「测试用例」页的「回收站」先还原，防止同一用例被重复挂账。

## 常见问题

- **申请是哪来的？我没在页面上点过申请。** 目前的申请来源是外部 Agent 经 MCP delete_case 工具发起，本页只负责处理、不负责发起；空态提示里也写明了这个来源。
- **行上的「批准」「拒绝」按钮不见了。** 只有管理员和本项目负责人会看到处理按钮，其他成员看到的是「等待审批人处理」；如果你就是负责人却看不到按钮，先确认顶栏切到了申请所属的项目，再点「查询」重读。
- **批准之后用例还能找回吗？** 能。批准只是软删：用例进入「测试用例」页的「回收站」，30 天内可还原；超期未还原才会被保留策略清理。
- **为什么有的申请批不了，提示用例已在回收站？** 目标已经在回收站说明它已被删过一次，系统拒绝重复申请并请你先到回收站还原该用例，再重新走发起与审批。$mdz$, 2, '2.58', 'zh', 'ai', 'pending_review'),

('P', 'Delete approvals: agent-requested case deletions, approved or rejected here', $mde$## Delete approvals: what you can do here

This page is the confirmation gate for a dangerous operation. When an external agent asks to delete a test case through the MCP delete_case tool, nothing is deleted straight away: a pending request is booked here first, and only when an administrator or the owner of that project presses Approve does the deletion take effect. Accidental loss therefore keeps a second chance - even an approval only soft-deletes the case into the recycle bin, restorable within 30 days.

- Table columns: Target (type tag plus case number and title), Request reason, Status, Rejection reason, Submitted at, Handled at.
- Status filter: All statuses, Pending, Approved, Rejected; it defaults to Pending, which is exactly the queue an approver works through.
- Approve and Reject are open to administrators and project owners only; other members can read the ledger but the row shows Waiting for approver or Handled instead of buttons.
- The page is sliced by the project chosen in the top bar, so only that project's requests appear.

## Overall workflow

An external agent files a request through delete_case → it lands here as Pending → the approver opens this page from the sidebar → keeps Pending in the status filter and presses Query → reads Target and Request reason → presses Approve (soft-delete into the recycle bin) or Reject (a reason is required and the applicant is notified) → the ledger updates at once and the applicant receives an in-app notice.

## How to use it, step by step

1. Pick the project in the top bar first; this page reads per project. When the bar holds no project yet the page says You have not joined any project yet - join or create one before continuing.
2. The status filter already reads Pending, so press Query to load the queue. To review history, switch to Approved, Rejected or All statuses and press Query again.
3. Before deciding, read two columns: Target carries the case type tag with its number and title, and Request reason holds the applicant's explanation. To verify the case itself, note its number, find it on the Test cases page, then come back here.
4. Pressing Approve opens a dialog that states the consequence: after approval the target is soft-deleted into the recycle bin and stays restorable for 30 days. After you confirm, the toast reads Approved - the target is now in the recycle bin and the row turns Approved. If you change your mind, open the Recycle bin drawer on the Test cases page and restore it within the window.
5. Pressing Reject requires a rejection reason first (it is sent to the applicant with the notice), for example The case is still referenced by the traceability chain. On success the toast reads Rejected - the applicant will be notified, the case is untouched, and your reason shows in the Rejection reason column.
6. When several people run one project, the row in your hand may already have been handled: the page reports that the request was handled by someone else - press Query to reload the latest state without leaving the page.
7. If the table feels cramped, use the column-settings popover on the right of the filter band: show or hide columns, reorder them, or switch to the compact density. The view persists in your own browser preferences and never changes what colleagues see.

## What the system does behind each step

- Requests are created by the platform MCP delete_case tool: the server books the applicant, the target case and the reason as a Pending row and leaves the case itself untouched.
- Handler rights are decided server-side: only a platform administrator or the owner of the current project may approve or reject; any other caller of the handling endpoint is rejected outright, and hiding the buttons in the UI is only the mirrored behaviour.
- Approve commits in two steps: the request state advances from Pending to Approved under optimistic concurrency (if another handler got there first, zero rows update and the page reports the request was handled by someone else), then the target case is soft-deleted - flagged into the recycle bin rather than physically erased - while a transition audit row is written and the applicant gets an in-app notification.
- Reject also runs through the state machine with a mandatory reason; the reason is echoed in the Rejection reason column, the case stays exactly as it was, and the applicant is notified with it.
- Header sorting (Target, Status, Submitted at, Handled at) is executed server-side over every row under the current filter, not just the loaded page; the two free-text columns deliberately offer no sort.
- A request whose target case already sits in the recycle bin is rejected on creation, pointing the caller to restore the case first - so one case can never pile up duplicate requests.

## Frequently asked questions

- **Where do these requests come from? I never filed one on a page.** Today the source is an external agent calling the MCP delete_case tool; this page handles requests, it does not create them - the empty state states the same source.
- **The Approve and Reject buttons are missing from a row.** Only administrators and the owner of this project see the action buttons; everyone else sees Waiting for approver. If you are the owner and still see no buttons, confirm the top bar holds the project the request belongs to, then press Query to reload.
- **Can a case come back after I approve?** Yes. Approval is only a soft delete: the case moves into the Recycle bin drawer on the Test cases page and stays restorable for 30 days; only after the window does the retention job clean it up.
- **Why does some request refuse to approve, saying the case is already in the recycle bin?** The target was already deleted once, so the system rejects the duplicate request and asks you to restore the case from the recycle bin first, then run the request flow again.$mde$, 2, '2.58', 'en', 'ai', 'pending_review'),

('M', '审计日志：谁在什么时候改了什么，改前改后一比可见', $mdz$## 审计日志：这一页能做什么

审计日志回答追溯类问题：谁、在什么时候、对哪个对象、做了什么动作，改之前和改之后分别是什么。系统里每一次配置与业务写操作都会在这里留下一条不可改的记录，排查「这个值是谁改的」「发布前有没有人动过开关」都从这一页进。

- 台账列：ID、操作人、对象类型、对象 ID、动作、操作时间，行点开「审计详情」看字段级「操作前 → 操作后」对比。
- 筛选：对象类型下拉（可输入搜索，如系统配置、大模型配置、角色）、动作输入框、对象 ID 输入框。
- 「链完整性校验」按钮一键确认整本账没有被篡改，「CSV 导出」把当前筛选结果下载留档。
- 本页需要「审计日志查看」权限，没有权限的用户侧栏里看不到这个入口。

## 总体流程

侧栏进入审计日志 → 需要时按对象类型/动作/对象 ID 缩小范围点「查询」 → 点行开「审计详情」核对字段变化 → 合规抽查时点「链完整性校验」看横幅结果 → 需要留档时点「CSV 导出」下载。

## 怎么用（按操作顺序）

1. 从侧栏打开「审计日志」，表格默认倒序展示最近的记录，每页 20 条，底部翻页。加载失败时页面会提示重新进入本页重试，仍失败打开顶部「?」查看本页帮助。
2. 想查某类改动：在「对象类型」下拉里选类型，或在「动作」框里填动作名（如 update），或在「对象 ID」框里填具体编号，然后点「查询」；三个条件可以叠用。
3. 想看一条改动的全貌：点击该行任意位置（或行尾「详情」）打开「审计详情」——上半部分列操作人、操作时间、对象类型、动作、对象 ID，下半部分是「字段变更对比（before → after）」，一行一个字段，左侧是操作前的值，右侧是操作后的值。
4. 详情里出现「无字段级差异（快照为空）」或「该操作仅记录事件轨迹，无字段快照可对比」时，说明这类动作本身没有字段级改动（例如仅记录轨迹的操作），这是如实反馈，不是数据丢了。
5. 「操作人」列显示「系统」的记录由自动任务触发，不是某个具体的人；其余显示用户名，查不到用户名时以「用户#编号」占位。
6. 定期合规抽查：点「链完整性校验」，横幅给出结果——绿色「哈希链完整（N 条，校验于 时间）」说明账本自校验点起没有被外部改动或删除；红色「哈希链断裂于第 X 条——请立即上报安全管理员排查」出现时，把横幅里的序号原样报给安全管理员，校验只披露断点序号，不展示链内容。
7. 记录很多时点校验会提示「链较大，已转入后台校验任务，请稍候」——保持本页开着，后台任务完成后横幅自动更新终态，不需要反复点按钮。
8. 留档取证：点「CSV 导出」下载当前筛选条件下查到的全部记录（文件名「审计日志」，含操作前后快照两列），成功后提示「已导出 N 条审计记录」；数据量大时先用对象类型或对象 ID 缩小范围再导出。

## 操作背后系统做了什么

- 每次写操作都由服务端审计组件在业务变更的同一笔事务里记录：操作人、对象类型、对象 ID、动作与字段级前后快照一起落库，不会出现「改了没记上」；业务失败回滚时记录也不误写。
- 记录按哈希链串接：每条记录的摘要都由前一条参与计算，形成不可无痕改动的序列；「链完整性校验」逐条重算这条链，任何被外部修改或删除的历史记录都会在断点序号上暴露。小账当场同步校验，大账自动转入后台任务并轮询回横幅。
- 查询、排序、导出都在服务端对全量数据执行：表头排序作用于筛选条件下的全部记录而不是一页；导出沿用页面上的筛选条件，导出的行集与屏幕所见同一口径。
- 操作人 ID 会解析成用户名显示，解析不到时保留「用户#编号」，自动任务归名为「系统」。
- 审计记录有保留周期，到期由后台保留任务自动清理；页面本身没有任何修改或删除记录的入口，只读是唯一形态。

## 常见问题

- **侧栏里找不到「审计日志」入口？** 本页需要「审计日志查看」权限，请先联系管理员开通；没有权限时入口不展示，不是页面故障。
- **为什么有的详情没有字段对比？** 两种如实情形：「无字段级差异（快照为空）」表示这次改动前后值相同或该动作不存快照；「该操作仅记录事件轨迹，无字段快照可对比」表示该类动作按设计只记轨迹。两者都不是记录缺失。
- **看到「哈希链断裂于第 X 条」怎么办？** 停止自行处理，把横幅显示的断点序号立即上报安全管理员排查。校验接口有意只披露序号、不返回链内容，避免把审计细节二次泄露。
- **导出的 CSV 和屏幕上的行数为什么可能不同？** 导出只跟随筛选条件（对象类型/动作/对象 ID），不跟随你在屏幕上手动挑过的列；想核对同一集合，先点「查询」再导出。$mdz$, 2, '2.58', 'zh', 'ai', 'pending_review'),

('M', 'Audit logs: who changed what when, with a before-and-after view', $mde$## Audit logs: what you can do here

The audit log answers traceability questions: who changed which object, when, doing what, and what the values were before and after. Every configuration and business write in the system books an immutable line here, so investigations like "who flipped this switch?" or "was anything touched before the release?" start on this page.

- Table columns: ID, Operator, Object type, Object ID, Action, Operated at; opening a row shows the Audit detail with a field-level before-and-after comparison.
- Filters: an Object type dropdown (type to search, e.g. System config, LLM config, Role), an Action input and an Object ID input.
- The Verify chain button proves the whole ledger is untampered; the Export CSV button downloads the current filter result for archiving.
- The page needs the audit-log view permission; users without it never see the menu entry.

## Overall workflow

Open the page from the sidebar → narrow with object type / action / object ID and press Query when needed → click a row to open the Audit detail and read the field changes → for a compliance spot-check press Verify chain and read the banner → when evidence must be archived, press Export CSV.

## How to use it, step by step

1. Open Audit logs from the sidebar; the table lists the newest records first, 20 per page, with paging at the bottom. If loading fails, re-enter the page as the message advises; if it still fails, open the ? icon at the top for this page's help.
2. To find a class of change, pick a type in the Object type dropdown, type the action name (for example update) in the Action box, or enter a concrete value in the Object ID box, then press Query. The three conditions stack.
3. To read one change in full, click anywhere on the row (or Detail at its end): the Audit detail header lists operator, time, object type, action and object ID, and the lower half is the field change comparison (before to after) - one field per row, the pre-operation value on the left and the post-operation value on the right.
4. When the detail says no field-level difference (snapshot empty) or that the operation only records an event trace with no snapshot, that action genuinely carries no field diff by design. It is an honest statement, not missing data.
5. A row whose Operator shows System was triggered by an automated task rather than a person; other rows resolve to user names, falling back to User #id when a name cannot be resolved.
6. For a periodic integrity check press Verify chain and read the banner: a green Hash chain complete (N rows, checked at ...) means nothing was externally modified or removed since the check point; a red chain-broken banner names the broken row number - report that number verbatim to the security administrator. The check deliberately discloses only the break position, never the chain content.
7. With a large ledger the button reports that the chain is big and the check moved to a background task - keep the page open; when the task finishes, the banner updates itself, so there is no need to press the button again.
8. To archive evidence press Export CSV: it downloads every row matching the current filters into a file named 审计日志.csv, including the before and after snapshot columns, and confirms with Exported N audit records. For very large sets, narrow by object type or object ID first.

## What the system does behind each step

- Each write is booked by the server-side audit component inside the same transaction as the business change: operator, object type, object ID, action and field-level before/after snapshots persist together, so a change can never succeed without a record - and a rolled-back change never books a false one.
- Records are chained by hash: each entry's digest is computed over its predecessor, forming a sequence that cannot be edited without a trace. Verify chain recomputes the whole chain, and any externally modified or deleted row surfaces as the break position. Small ledgers verify synchronously; large ones switch to a background task whose result the page polls into the banner.
- Query, sorting and export all run server-side over the full dataset: header sorting ranks every row under the current filter, not just the loaded page, and the export follows the on-screen filters so the downloaded set matches what you saw.
- Operator IDs are resolved to user names for display, falling back to User #id, and automated tasks are surfaced as System.
- Audit rows age out through the retention job on a configured period; the page offers no edit or delete entry at any time - read-only is its only shape.

## Frequently asked questions

- **The sidebar has no Audit logs entry.** The page requires the audit-log view permission; ask an administrator to grant it. Hiding the entry without permission is by design, not a broken page.
- **Why does some detail show no field comparison?** Two honest cases: no field-level difference (snapshot empty) means the values were the same or the action stores no snapshot, and trace-only wording means the action records an event without snapshots by design. Neither is a data gap.
- **The banner says the chain is broken at row X - what now?** Stop your own handling and report the break number shown in the banner to the security administrator immediately. The verify endpoint only exposes the position, never the chain content, so no audit detail leaks through the check itself.
- **Why might the CSV differ from what is on screen?** The export follows the filters (object type / action / object ID) but not the columns you personally hid through column settings. Press Query, then export, to keep the two views in the same scope.$mde$, 2, '2.58', 'en', 'ai', 'pending_review')
ON CONFLICT (domain_code, sort_no, lang) DO NOTHING;
