-- Migration V850: rewrite the model-access help chapter around the three model
-- types (generation, embedding, vision) after the catalogue unification landed.
-- The page now manages all three types (radio in create/edit, type column,
-- per-type default tags, per-shape test run), and the vision model is no longer
-- configured through system-config keys. zh and en track the same batch (help
-- bilingual rule); chapter keeps the six-section skeleton; step numbering in the
-- previous text skipped item 4 and is corrected here.
-- Idempotent replay: whole-body replacement guarded by a marker absent from the
-- old text, so a second replay changes nothing.

UPDATE tp_help_doc
SET body_md = $hb850zh$## 这一页能做什么
平台所有的 AI 能力——生成用例、评审建议、脚本编写、文档提取、页面元素识别——背后都靠大模型干活。三类模型（生成模型、Embedding、视觉模型）都集中在这一页管理：列表可按类型筛选，表单按类型切换必填项，默认标记按类型各管各的。这一页解决三件事：接哪个模型（换成任意 OpenAI 兼容接口即可）、密钥怎么安全维护（录入后全网打码、原文不可回看）、token 用量怎么被管住（项目月度预算，到八成预警、用完熔断，下月自动恢复）。配置改完即时生效，不用重启服务，也不影响已经生成的历史结果。

入口：左侧菜单「系统管理 → 大模型配置」。用量与成本在报表中心的成本看板查看。

## 总体流程
按类型登记模型服务 → 录入密钥 → 试跑验证连通 → 每类各设默认 → 设置项目月度预算 → AI 任务照常发起 → 预警与熔断自动生效 → 成本看板回看用量。
- 按类型登记：新增弹窗的「模型类型」三选一——生成模型负责对话与用例产出，Embedding 负责知识库向量化（需填向量维度），视觉模型负责界面截图理解；填好接口地址与模型名，保存即接入。
- 录入密钥：仅本页可写入，保存后一律打码显示。
- 连通验证：弹窗内可先点「测试」试跑，保存时再发起一次真实探测，不通当场报错。
- 每类各设默认：默认标记按类型独立，三类互不顶替；任务没有单独指定模型时，按所需类型走各自的默认项。
- 设置预算：每项目一个月度 token 预算，八成预警、用尽熔断。
- 热更生效：保存后下一个请求即用新配置，无需重启服务。
- 用量回看：成本看板按项目、按任务列实际消耗。

## 怎么用（按操作顺序）
1. **接入三类模型**：进「系统管理 → 大模型配置」，点「新增模型」，先选「模型类型」，再逐项填接口地址、模型名、温度等参数，保存生效。可随时切换供应商，切换只影响之后的新任务，历史用例与评审记录不变。选 Embedding 时要填「向量维度」（须与向量表一致）；选视觉模型时按截图理解用途填端点即可。列表上方可用「类型筛选」只看某一类，「类型」列逐行标明 生成 / Embedding / 视觉。
2. **维护密钥**：密钥只在本页录入，保存后任何人都只能看到打码形式，原文不可回看；需要更换就重新录入新值，旧值即刻失效。忘记密钥不用找平台客服——密钥从未以任何可读形式离开过这一页，去模型供应商侧重置后回来重录即可。
3. **保存前试跑**：新增或编辑弹窗左下角有「测试」按钮，不用先保存，就对当前填写的 Base URL、模型名称与 API Key 草稿发起一次真实请求；试跑不会写入任何配置。三类模型按各自形态发起：生成模型发一条对话，Embedding 发一次向量化，视觉模型带一张测试图走一次截图理解。回执区实时显示请求摘要与阶段计时（响应头、首字、完成），通过后给出 tokens 输入/输出计数；未通过时点名原因并给出修法（无法连接、超时、鉴权失败、模型名不存在、供应商限流等）。每人每分钟最多试跑 6 次（可在「系统管理 → 系统配置」调整参数 llm.probe.max-per-minute，取值 1-60，保存后立即生效），单次等待上限 60 秒（同页参数 llm.probe.timeout-seconds，取值 1-600）。编辑态密钥留空时按已保存的旧密钥试跑，屏幕上不会回显密钥原文。
4. **每类各设一个默认**：行内开关把该模型「设为默认」，列表标签分别显示「系统默认」（生成）、「Embedding 默认」或「视觉默认」。默认标记按类型互不冲突：同一类型内新设默认会把旧默认改回「非默认」，不同类型之间各自独立。生成任务走生成模型的默认项，知识库检索走 Embedding 的默认项，元素测绘、界面截图理解、文档图片解析、失败截图归因走视觉模型的默认项；项目详情「大模型」页签里单独指定过模型的项目，以项目指定为准。
5. **设置预算**：为各项目设月度 token 预算。用到八成时项目负责人收到预警，用尽后新发起的 AI 任务被拦下并明确提示原因，下个自然月自动恢复；预算可随时调整，调高即时生效。
6. **回看用量**：报表中心的成本看板按项目、按任务列出实际消耗；发起任务前页面还会给出本次预计消耗，便于安排批量任务的时机。

## 操作背后系统做了什么
- 所有大模型调用统一走接入层：超时或失败自动重试，连续失败转入降级路径并把任务留在队列里不丢；接入层按配置把请求发往你登记的服务，代码里没有任何写死的供应商。
- 任务运行时按所需类型从本页登记的模型里选取：项目指定过就用指定的，没指定就用该类型的默认项；该类型没有任何可用模型时，任务会给出点名原因的提示，不会静默跳过。视觉相关能力（元素测绘、界面截图理解、文档图片解析、失败截图归因）与生成、检索一样，只认本页登记的模型，系统配置里已经没有视觉模型的填写项。
- 生成、评审等重任务全部进后台队列异步执行，页面展示实时进度，你可以离开再回来看结果。
- 密钥加密存储，界面强制打码；日志与报错文本经检查不会带出密钥内容。
- 用量记录以模型服务实际返回的计数为准（校准值），看板数字与供应商账单口径一致；任务前展示的预计消耗是估算值，两者可能有出入。
- 模型与预算配置热更新：保存即生效于下一个请求，无需重启，历史数据不受影响。

## 常见问题
- **为什么 AI 任务突然都提交不了了？** 大概率项目月度预算已熔断。看提示里的项目名与预算数字，等下月恢复或请管理员在「系统管理 → 大模型配置」调高预算。
- **换了模型后老用例会不会变？** 不会。模型配置只管新发起的任务，历史结果原样保留；想按新模型重做，对相关需求点重新发起生成即可。
- **保存配置时报「连通失败」怎么办？** 提示会点名是哪一步不通（地址不可达 / 密钥无效 / 模型名不存在）。按原因回到供应商控制台核对接口地址与密钥后重录。
- **实际用量为什么比预估高？** 预估是近似值，真实数字以模型服务返回的校准计数为准，成本看板看的都是校准值。
- **三类模型都标了「默认」，会互相顶掉吗？** 不会。默认标记按类型各管各的，同一时刻每类至多一条默认；给视觉模型设默认，不影响生成模型与 Embedding 的默认项。
- **视觉模型要在哪里配？** 就在这页：「模型类型」选「视觉模型」新增即可，不需要也不存在系统配置里的视觉模型参数。
- **删除模型时提示无法删除怎么办？** 被项目选用的模型不能直接删：先到对应项目详情的「大模型」页签把「当前模型」改为其它模型并点「保存模型配置」，再回来删除。
- **想临时换备用供应商怎么办？** 在同一类型下同时登记两家服务，把启用项切到备用方并通过连通验证，之后新任务即走备用；切回时历史配置和结果都在，随时可回。
- **试跑和保存时的连通验证有什么区别？** 试跑只作用于弹窗里当前填写的草稿、不会写入配置，可以反复用来调参；保存时系统还会按最终配置做一次真实探测，两者都通过才算接入成功。试跑有每分钟次数与单次时限约束，超出会提示稍后重试。$hb850zh$
WHERE domain_code = 'E' AND lang = 'zh'
  AND title = '大模型接入、密钥与用量治理'
  AND body_md NOT LIKE '%三类模型（生成模型、Embedding、视觉模型）%';

UPDATE tp_help_doc
SET body_md = $hb850en$## What you can do here
All AI capabilities on the platform—generating test cases, review suggestions, script writing, document extraction, and page-element recognition—are powered by large models behind the scenes. All three model types (generation, embedding and vision) are now managed on this single page: the list filters by type, the form switches required fields by type, and the default flag is kept per type independently. This page solves three things: which model to connect (you can switch to any OpenAI-compatible interface), how to maintain keys securely (after entry they are masked across the system and the original cannot be viewed again), and how token usage is controlled (project monthly budget, warning at 80%, circuit breaker when exhausted, automatic recovery next month). Configuration changes take effect immediately; no service restart is needed, and historical results already generated are not affected.

Entry: left menu 'System Management → LLM Configuration'. Usage and cost are viewed in the cost dashboard in Report Center.

## Overall workflow
Register a service per model type → enter key → test-run to verify connectivity → set one default per type → set project monthly budget → AI tasks start as usual → warnings and circuit breaker take effect automatically → review usage in the cost dashboard.
- Register per type: the 'Model Type' radio in the create dialog offers three choices—Generation (chat and case output), Embedding (knowledge-base vectorization, requires a vector dimension) and Vision (understanding UI screenshots); fill the endpoint URL and model name, save to connect.
- Enter key: only writable on this page; after saving it is always displayed masked.
- Connectivity verification: in the dialog you can first click 'Test' to try a run; when saving, a real probe is started again, and if it fails an error is shown immediately.
- One default per type: default flags are independent across the three types and never replace each other; a task that does not pick a model explicitly uses the default of the type it needs.
- Set budget: each project has a monthly token budget, warning at 80%, circuit breaker when exhausted.
- Hot update takes effect: after saving, the next request uses the new configuration; no service restart is needed.
- Usage review: the cost dashboard lists actual consumption by project and by task.

## How to use it, step by step
1. **Connect the three model types**: Go to 'System Management → LLM Configuration' and press 'Add Model'. Pick 'Model Type' first, then fill the endpoint URL, model name, temperature and other parameters item by item, and save to take effect. You can switch providers at any time; switching only affects new tasks afterward, and historical test cases and review records remain unchanged. Embedding rows require the 'Vector Dimension' (must match the vector table); a vision row just needs the endpoint used for screenshot understanding. Above the list, 'Type Filter' narrows rows to one type, and the 'Type' column labels each row Generation / Embedding / Vision.
2. **Maintain keys**: Keys are entered only on this page. After saving, anyone can see only the masked form, and the original cannot be viewed again. To change a key, enter a new value again; the old value becomes invalid immediately. If you forget a key, you do not need to contact platform support—the key has never left this page in any readable form. Reset it on the model provider side and come back to enter it again.
3. **Test-run before saving**: In the lower-left corner of the add or edit dialog there is a 'Test' button. Without saving first, it sends a real request using the Base URL, model name and API Key draft currently filled in; the test run does not write any configuration. Each type probes in its own shape: generation sends one chat message, embedding sends one vectorization request, and vision attaches a tiny test image to check screenshot understanding. The receipt area shows the request summary and stage timings in real time (response headers, first token, completion). If it passes, it gives input/output token counts. If it fails, it names the reason and gives a fix (cannot connect, timeout, authentication failure, model name does not exist, provider rate limiting, etc.). Each person can test-run at most 6 times per minute (the parameter llm.probe.max-per-minute can be adjusted in 'System Management → System Configuration'; value range 1–60, takes effect immediately after saving), and a single wait is capped at 60 seconds (same page parameter llm.probe.timeout-seconds, value range 1–600). In edit mode, if the key is left blank, the test run uses the saved old key, and the original key text is not echoed on screen.
4. **Set one default per type**: The in-row switch marks a model 'Set as default'; list tags then read 'System Default' (generation), 'Embedding Default' or 'Vision Default'. Default flags never collide across types: within one type, marking a new default moves the old one back to 'Not Default'; between types each default stands on its own. Generation tasks follow the generation default, knowledge-base retrieval follows the Embedding default, and element surveys, UI screenshot understanding, document image parsing and failure-screenshot attribution follow the Vision default. A project that picked a model explicitly in its detail 'LLM Model' tab keeps its own choice.
5. **Set budgets**: Set a monthly token budget for each project. When 80% is used, the project owner receives a warning. When the budget is exhausted, newly started AI tasks are blocked with a clear reason, and they recover automatically in the next calendar month. The budget can be adjusted at any time; raising it takes effect immediately.
6. **Review usage**: The cost dashboard in Report Center lists actual consumption by project and by task. Before starting a task, the page also shows the estimated consumption for this task, so you can arrange the timing of batch tasks.

## What the system does behind each step
- All large model calls go through the unified integration layer: on timeout or failure it retries automatically; after repeated failures it switches to a degraded path and leaves tasks in the queue without losing them. The integration layer sends requests to the service you registered according to the configuration; there is no hard-coded provider anywhere in the code.
- At task time the system selects the model by the required type from this page's registry: a project-level pick wins, otherwise the default of that type is used; when a type has no usable model the task stops with a message naming the reason instead of passing silently. Vision capabilities (element surveys, UI screenshot understanding, document image parsing, failure-screenshot attribution) resolve their model from this page exactly like generation and retrieval—the system-configuration page no longer holds any vision model field.
- Heavy tasks such as generation and review all go into the background queue and run asynchronously. The page shows real-time progress, and you can leave and come back to see the results.
- Keys are stored encrypted, and the interface forces masking. Logs and error text are checked and do not expose key content.
- Usage records are based on the counts actually returned by the model service (calibrated values). Dashboard numbers use the same basis as provider bills. The estimated consumption shown before a task is an estimate, and the two may differ.
- Model and budget configurations are hot-updated: saving takes effect for the next request without restart, and historical data is not affected.

## Frequently asked questions
- **Why can all AI tasks suddenly no longer be submitted?** Most likely the project monthly budget has tripped the circuit breaker. Check the project name and budget number in the prompt, wait for next month's recovery, or ask an administrator to raise the budget in 'System Management → LLM Configuration'.
- **Will old test cases change after switching models?** No. Model configuration only affects newly started tasks; historical results are kept as-is. If you want to redo them with the new model, start generation again for the relevant requirement points.
- **What should I do if 'connectivity failed' is reported when saving configuration?** The prompt names which step failed (address unreachable / key invalid / model name does not exist). Based on the reason, go back to the provider console, check the endpoint URL and key, and enter them again.
- **Why is actual usage higher than estimated?** The estimate is approximate. The real number is based on the calibrated counts returned by the model service, and the cost dashboard always shows calibrated values.
- **All three types show a default tag—do they override each other?** No. Default flags are scoped per type, and each type has at most one default at a time. Making a vision row default does not touch the generation or embedding defaults.
- **Where do I configure the vision model?** Right here: add a row with 'Model Type' set to Vision. There is no vision model field left on the system-configuration page.
- **A model cannot be deleted and says it is in use—what now?** Models picked by projects cannot be deleted directly: open the project's detail 'LLM Model' tab, switch 'Current Model' to another model, press 'Save Model Configuration', then delete here.
- **What if I want to temporarily switch to a backup provider?** Register both services under the same type, switch the enabled row to the backup provider, and pass connectivity verification. New tasks will then use the backup; when you switch back, historical configurations and results are still there and you can return at any time.
- **What is the difference between a test run and the connectivity verification when saving?** A test run only applies to the draft currently filled in the dialog and does not write configuration. You can use it repeatedly to tune parameters. When saving, the system also performs a real probe using the final configuration; integration succeeds only when both pass. Test runs are limited by per-minute count and a single-run time limit; if exceeded, you are prompted to try again later.$hb850en$
WHERE domain_code = 'E' AND lang = 'en'
  AND title = 'LLM integration, keys, and usage governance'
  AND body_md NOT LIKE '%three model types (generation, embedding and vision)%';
