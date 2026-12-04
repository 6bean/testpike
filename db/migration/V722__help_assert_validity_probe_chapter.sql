-- Help chapter for the assertion-validity probe (response perturbation
-- re-check). The kill-rate badge on the case detail page and the kill-rate
-- column on the coverage matrix are new user-visible capability surfaces, so
-- the chapter travels in the same batch (behaviour and chapter move
-- together). Section names and step wording quote the labels actually
-- rendered on screen; every claim below matches the shipped read doors.
-- Idempotent on replay: the ON CONFLICT clause rewrites the same row, a
-- second run changes nothing beyond updated_at.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version) VALUES
('X', '断言有效性探针：怎么确认用例的断言真的锁住了返回数据', $mdavp$
## 这一页能做什么
用例里的断言有一种隐蔽风险：写得过空的断言不管接口返回什么都通过，「执行通过」就失去了意义。平台为此增加了断言有效性探针——在测试环境里故意把接口响应改写一遍（字段置空、边界翻转、精度截断、状态码篡改、数组清空五种扰动），再重跑用例：断言翻红，说明它真的锁住了返回数据，计一次「杀断」；断言不翻红，说明它对数据变化不敏感，计一次「漏检」。用例详情页的「断言有效性」区块和「覆盖矩阵」的「杀断率」列把这两个数摆到明面上，帮测试负责人一眼挑出「怎么扰动都不报警」的可疑用例。这项检查不改任何用例内容，也不影响正式执行结论。

## 总体流程
用例批准进入可执行集 → 系统定时扫描下发抽样复跑任务（或手动立即执行）→ 执行器在测试环境按扰动改写响应重跑 → 断言翻红计杀断、不翻红计漏检、逐行记入探针账 → 用例详情「断言有效性」区块与「覆盖矩阵」杀断率列刷新

## 怎么用（按操作顺序）
1. 确认开关：到「系统设置 → 参数设置」检查 exec.perturb.enabled（断言扰动复验开关），缺省为开启；想暂停复跑改成 false，保存后立即生效，无需重启。
2. 控制体量：同页两个参数管复跑规模——exec.perturb.sample-rate 是被扰动断言行的复跑抽样百分比（整数 0~100，默认 100 全量复跑，0 表示暂不下发）；exec.perturb.batch-max 是单轮最多下发的复跑任务数（默认 20，超出的断言行顺延到下一轮）。
3. 限定扰动族（可选）：exec.perturb.families 填逗号分隔的扰动族清单（field_null 字段置空、boundary_flip 边界翻转、precision_trunc 精度截断、status_tamper 状态码篡改、array_clear 数组清空）；留空为全部开放，清单之外的族改用 field_null 执行。
4. 不等定时轮：探针每 6 小时自动扫一轮。想马上补一轮，到「调度健康」页点「立即执行」，在弹窗的任务清单里选 assertionPerturbProbeSweep，当轮即下发（受上面的单批上限约束）。
5. 看结果：「结果与缺陷 → 覆盖矩阵」新增「杀断率」列，口径是生效探针中转红的占比，从没跑过探针的用例显示「未探针」；打开「用例详情」，「断言有效性」区块给出 杀断率、生效探针、杀断、漏检 四个数，旁边还有本轮探针的改写说明。
6. 处理漏检：杀断率低或存在漏检记录，说明断言对返回变化不敏感，通过结论不可靠。到「需求与生成 → 用例管理」打开该用例，给关键返回字段补充字段级断言或收紧期望值；改完等下一轮探针自动复验，不需要任何手动登记。

## 操作背后系统做了什么
- 扰动只发生在复跑任务收到的响应上：执行器在测试环境发出请求后，按任务附带的扰动指令改写拿到的响应（置空某字段、翻转边界值、截断精度、篡改状态码、清空数组），接口本身的数据与真实返回零改动；扰动只走测试环境，对生产环境永不自动执行。
- 每次复跑逐行记探针账：扰动族、改写了哪个字段、断言是否翻红都在账上可查。杀断率的分母是「生效探针」——真实执行且成功施加扰动的断言行；没施加到扰动的行不计入分母，避免把「没测到」当成「测过了」。
- 探针结果只做只读展示：不修改用例内容、不改变评审状态、不混入用例的正式执行历史；用例还没跑过探针时，详情显示「暂无断言探针数据（未跑探针，或探针未改写响应）」，这是状态说明不是报错。
- 相关参数全部在「系统设置 → 参数设置」热更：exec.perturb.enabled、exec.perturb.sample-rate、exec.perturb.families、exec.perturb.batch-max，保存后立即生效；填了无效值时会自动回退默认值并在页面上点名参数名。

## 常见问题
- 杀断率 100% 和 30% 分别意味着什么？ 100% 表示每种扰动都被断言抓到，断言可信；30% 表示相当一部分断言对返回变化无感，对应的「漏检」行要逐个补断言。这项指标衡量的是断言质量，不是接口质量。
- 为什么我的用例一直显示「未探针」？ 探针只覆盖已批准且可执行的用例；刚批准的用例要等下一轮扫描（每 6 小时一轮），急用时到「调度健康」页点「立即执行」选 assertionPerturbProbeSweep 补一轮。也可能是抽样比例调低了——到「系统设置 → 参数设置」核对 exec.perturb.sample-rate。
- 探针复跑会不会把执行历史弄脏？ 不会。复跑结果单独记在探针账里，用例正式执行历史的最近结论保持原样，覆盖矩阵与报告读数不受影响。
- 改了 batch-max 为什么感觉没生效？ 参数对新下发轮次立即生效，但已经在途的复跑任务按下发时的指令跑完；另外用例多时单轮受上限约束，全部覆盖需要几轮，等一两轮再看杀断率变化。
- 「漏检」的用例要不要下线？ 不必下线，按第 6 步补断言即可。补完后下一轮探针会自动重新判定，杀断率随之更新；漏检记录留在探针账上可回溯，方便对照改进前后。
$mdavp$, 14, '1.0')
ON CONFLICT (domain_code, sort_no) DO UPDATE SET title = EXCLUDED.title, body_md = EXCLUDED.body_md, version = EXCLUDED.version, updated_at = now();
