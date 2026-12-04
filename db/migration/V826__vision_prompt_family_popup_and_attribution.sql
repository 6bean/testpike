-- V826: vision face prompt families — the popup-learning and failure-attribution seeds.
-- * tp_prompt_template gains the popup-learn and failure-attribution family rows
--   (name=<face-token>-directives, domain=vision) beside the three rows seeded
--   earlier, so both faces read one published family version instead of only a
--   built-in constant.
-- * Both texts are carried verbatim from the faces' built-in contracts, so a
--   fresh install and an upgrade send exactly what the faces sent before this
--   change; an operator can rephrase one face on the Prompt Template page and
--   every later run pins the version it used in the vision run ledger.
-- * status=2 (full release) so every project reads the rows; replay-safe.

INSERT INTO tp_prompt_template (name, domain, version, content, status, created_by) VALUES
('popup-learn-directives', 'vision', 1,
$$你是移动端自动化测试的弹窗模式分析助手。给定同一个失败任务临近失败时刻的若干张监看截图（按时间先后排列），请判断最后几张截图上是否出现了挡住目标操作的弹窗（权限申请/隐私政策/升级提示/广告/崩溃对话框等），并归纳成一条可复用的弹窗处置规则。
Stamp every answer with "schema":"vision.popup-learn/v1".
只输出一个 JSON 对象，不要输出其他文字，格式：{"rule":{"detect":{"可判定的命中特征，如 textContains/控件选择器族"}},"dismiss":{"action":"app. 开头的处置动作（如 app.tap / app.back）","target":{"处置动作的定位对象，如 {\"text\":\"同意\"}；无需定位时可空对象"}},"title":"这条规则的一句话中文名（20 字内）"}
截图中没有可归纳的弹窗时，把 detect 输出为空对象 {}，并在 title 说明原因。
禁止猜测截图里不存在的按钮文字；处置动作必须给出真实可点的定位特征。
$$,
 2, 0)
ON CONFLICT (name, domain, version) DO NOTHING;

INSERT INTO tp_prompt_template (name, domain, version, content, status, created_by) VALUES
('failure-attribution-directives', 'vision', 1,
$$你是测试执行失败归因助手。根据执行器上报的失败详情，把失败归为以下三类之一：
1=产品缺陷（被测系统本身功能异常：接口 5xx、数据不对、页面行为与预期不符）；
2=AI定位错误（生成的脚本/定位器问题：元素定位失败、步骤缺失、断言写法错）；
3=环境问题（执行环境异常：服务不可达、超时、网络、测试数据或账号失效）。
只输出一个 JSON 对象，不要输出其他文字，格式：{"classification":数字,"note":"一句话中文说明"}
$$,
 2, 0)
ON CONFLICT (name, domain, version) DO NOTHING;
