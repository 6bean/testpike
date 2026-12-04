-- Migration V766: the API-test help chapter follows the rebuilt run console
-- (collection rail / interface table / request workspace with run, process and
-- history tabs; immediate single-request runs; live process window; full
-- request and response exchange), and gains its English twin in the same file
-- so both languages ship together. Idempotent: the zh row is rewritten only
-- when the marker heading is absent, the en insert conflicts do nothing.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET title = '接口测试：把 HTTP 接口收进接口集，单发看结果、整集看过程',
    body_md = $mz$
## 这一页能做什么
日常验证后端接口（登录拿令牌、下单、查询返回对不对）不用开着命令行工具一条条敲。这一页把 HTTP 接口收进「接口集」：左栏浏览与搜索接口集和接口，中间编辑请求，右栏当场看这次发送的结果与过程；单条可以立即试，多条能整集发起回归，跑完的请求与响应完整留档，方便比对「这次和上次返回一样吗」。入口：左侧菜单「执行测试 → API 测试」。

## 总体流程（动线）
顶栏选项目 → 左栏选接口集或「全部接口」 → 中间选一条接口编辑 → 工具条「保存并运行」单发 → 右栏看结果、断言与完整交换 → 需要多条一起跑时用「运行整个接口集」，过程在「运行过程」页签里持续跟随 → 跑完的记录进「运行历史」。

## 怎么用（按操作顺序）
1. **选项目与接口集**：顶栏选项目，左栏列出本项目的接口集；点一个集展开它名下的接口，也可以切到「全部接口」按接口清单看本项目的所有端点。搜索框即时过滤，接口多的集会自动分批加载。
2. **编辑请求**：中间工作区填方法、路径（只填 / 开头段，域名由所选环境档案决定）、请求头、参数与断言；认证区可以选「登录态」，系统按该登录态保存的会话材料自动折算成请求头，密钥值不会显示在页面上。
3. **单条立即测试**：工具条点「保存并运行」——表单有未保存改动时先保存再发起，保存失败不会发起；按钮进入运行中状态，结果就地落在右栏，不弹窗打断。
4. **看完整交换**：右栏展开这一次运行的请求（方法、地址、头、体、耗时）与响应（状态码、头、体、字节数），下面是断言表（类型、期望、实际、结果、说明）；敏感头的值保持打码，展开明文需要再次通过登录与项目归属校验，并留下访问记录。
5. **整集回归与过程跟随**：接口集行的「运行整个接口集」按当前顺序发起，先给执行顺序与变量依赖预览，选好环境与失败策略后运行；「运行过程」页签以逐条追加的方式显示每一步的开始、结束、断言摘要与变量产出，可以往上翻看历史步骤，新消息到达时回到底部会有一个回底入口。
6. **回看历史**：每次运行都在「运行历史」留一行，点开任意一次可以看当时的完整交换数据与断言结果，用于定位「上次通过这次失败」这类变化；同一接口多次运行的记录按时间倒序排列，可以直接对照哪一步开始不一样。
7. **换环境再跑**：环境档案决定域名前缀与主机白名单，切环境只改选择、不动请求内容；变量在发送前的最后一刻替换，同一份请求可以在不同环境重复使用，不必复制副本。

## 操作背后系统做了什么
- 发送前服务端核对你对接口所属项目的访问权限，别人项目里的接口既看不到也发不出去。
- 选了登录态时，服务端按登录态的类型把会话材料折算成对应的请求头（Cookie 集合、令牌或浏览器整存快照），页面只显示头名与数量，不显示值。
- 单条即时测试与整集运行都交给执行机排队执行；整集运行时前一步的变量产出会传给后面的步骤，单条超时不影响其余步骤。
- 运行过程按事件逐条落库，页面上的过程窗只保留最近的若干条，往上翻可以回看之前的内容；每次运行的请求与响应快照一并留档，历史页签读的就是这份快照。
- 断言在服务端按你写的规则判定，响应字段可以一键插成断言；判定结果与历史记录共用同一份快照，回看时看到的就是当时的结果。

## 常见问题
- **选了登录态还是返回未登录？** 先看该登录态是否已过期或已停用（登录态账本里有状态与到期时间），再确认被测系统要求的头名与该登录态保存的类型一致；页面上显示的请求头名与数量可以核对是否带上了预期的头。
- **点了运行一直没动静？** 多半是当前没有在线的执行机，或所选环境档案没有配主机白名单；页面会给出等待原因，换一个可用环境或等执行机上线后会自动继续。
- **断言红了但接口其实正常？** 断言按你写的规则判，规则本身写错也会红；点开该条响应详情核对返回值形状再改断言。
- **历史里找不到某次运行的交换数据？** 运行历史按接口集与时间分页，先确认选中的集和页签；草稿运行也会留记录，带草稿标记，不会写进接口定义。
$mz$,
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'T'
  AND sort_no = 1
  AND lang = 'zh';

INSERT INTO tp_help_doc (domain_code, sort_no, lang, title, body_md, version) VALUES
('T', 1, 'en', 'API testing: keep HTTP endpoints in collections, run one and follow the whole set', $men$
## What you can do here
Checking backend endpoints by hand (fetch a token, place an order, confirm a response shape) does not need a command line. This page keeps HTTP endpoints in collections: browse and search collections and endpoints on the left, edit a request in the middle, and see the result and the process of this send on the right. You can try one endpoint immediately, run a whole collection as a regression, and every run keeps its full request and response for later comparison. Entry: the left menu "Execute tests → API testing".

## Overall workflow
Pick a project in the top bar → pick a collection or "All endpoints" on the left → pick an endpoint and edit it in the middle → press "Save and run" for a single send → read the result, assertions and the full exchange on the right → use "Run the whole collection" when several endpoints must run together and follow the progress in the "Run process" tab → finished runs land in "Run history".

## How to use it
1. **Pick a project and a collection**: choose the project in the top bar; the left rail lists this project's collections. Open one to see its endpoints, or switch to "All endpoints" for the project's endpoint list. Search filters as you type, and long lists load in batches.
2. **Edit the request**: fill the method, the path (start it with /; the host comes from the selected environment profile), the headers, the parameters and the assertions. In the auth area you can pick a saved login state; the system converts its stored session material into request headers, and secret values are never printed on the page.
3. **Test one endpoint**: press "Save and run" in the toolbar. Unsaved form edits are saved first; if saving fails the run does not start. The button shows a running state and the result appears on the right without a dialog.
4. **Read the full exchange**: the right panel expands this run into the request (method, URL, headers, body, elapsed time) and the response (status, headers, body, byte count), followed by the assertion table (type, expected, actual, result, note). Sensitive header values stay masked; revealing one requires the login and project ownership checks again and leaves an access record.
5. **Run the whole collection and follow it**: "Run the whole collection" starts in the current order, first showing the execution order and the variable dependencies; choose the environment and the failure policy, then run. The "Run process" tab appends each step's start, end, assertion summary and produced variables; scroll up to read earlier steps and use the back-to-bottom control when new events arrive.
6. **Look back**: every run leaves a row in "Run history"; open any of them to see the exchange data and assertion results captured at that time, which is how you tell "it passed last time, why not now".

## What the system does behind each step
- Before sending, the server checks your access to the project that owns the endpoint; endpoints from other projects are neither visible nor sendable.
- When a login state is selected, the server converts its stored session material into the matching request headers (cookie set, token, or a full browser storage snapshot). The page shows header names and counts, never the values.
- Single sends and collection runs are both queued on the executor. During a collection run the variables produced by a step are passed to later steps, and one slow step does not block the rest.
- Process events are stored one by one; the on-screen process window keeps only the most recent rows and lets you scroll back for earlier ones. The request and response snapshot of each run is stored too, and the history tab reads exactly that snapshot.
- Assertions are judged on the server by the rules you wrote, and any response field can be inserted as an assertion in one click. The verdict and the history share the same snapshot, so a look-back shows what was true at the time.

## Frequently asked
- **Why do I still get "not logged in" after picking a login state?** check whether that state has expired or been disabled in the login state ledger, then confirm the header name the target system expects matches the state's type. The request header names and counts on the page let you verify what was actually sent.
- **Why does nothing happen after I press run?** most often no executor is online, or the environment profile has no host allow-list. The page names the waiting reason; switch to a usable environment or wait for an executor and the run continues automatically.
- **Why did an assertion fail while the endpoint looks fine?** assertions follow your rules, and a wrong rule fails too. Open the response detail, check the returned shape, then adjust the assertion.
- **Where is the exchange data of a run I ran earlier?** run history pages by collection and time, so confirm the selected collection and the tab first. Draft runs are recorded too, marked as drafts, and never written into the endpoint definition.
$men$,
    (SELECT version FROM tp_help_doc WHERE domain_code = 'T' AND sort_no = 1 AND lang = 'zh'))
ON CONFLICT (domain_code, sort_no, lang) DO UPDATE SET title = EXCLUDED.title, body_md = EXCLUDED.body_md;
