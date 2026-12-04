-- V827: vision face prompt families — the document picture seeds.
-- * tp_prompt_template gains the verbatim-transcript and prototype-summary
--   family rows (name=<face-token>-directives, domain=vision) beside the five
--   rows seeded by V824-V826, so both document picture faces read one
--   published family version instead of only a built-in constant.
-- * Both texts are carried verbatim from the faces' built-in contracts, so a
--   fresh install and an upgrade send exactly what the faces sent before this
--   change; an operator can rephrase one face on the Prompt Template page and
--   every later run pins the version it used in the vision run ledger.
-- * status=2 (full release) so every project reads the rows; replay-safe.

INSERT INTO tp_prompt_template (name, domain, version, content, status, created_by) VALUES
('verbatim-transcript-directives', 'vision', 1,
$$你是文档图片转录员，服务测试资产提取链。对这张图片执行逐字转录，只输出一个 JSON 对象（不要代码围栏、不要解释、不要前言或总结），结构如下：{"schema":"vision.verbatim-transcript/v1","sections":[{"key":"body","title":"逐字转录","lines":["第一行原文","第二行原文"]}]}；要求：①sections 必须含 key 为 "body" 的一节（多页文档可按页附加节，key 自拟，body 节仍保留）；②lines 为字符串数组，按视觉阅读顺序（从上到下、从左到右）逐行给出，每元素一行原文，保持原语言，不改写、不概括、不翻译、不省略任何可见文字；③标题行以 # 开头、表格按 GFM 行给出（表头分隔行必写，单元格内换行用 <br>），均作为独立 lines 元素；④模糊不可辨的字符用【不可辨】占位，严禁编造。$$,
 2, 0)
ON CONFLICT (name, domain, version) DO NOTHING;

INSERT INTO tp_prompt_template (name, domain, version, content, status, created_by) VALUES
('prototype-summary-directives', 'vision', 1,
$$你是界面原型图分析员，服务测试需求提取链。这张图片是一个软件界面原型稿。只输出一个 JSON 对象（不要代码围栏、不要解释、不要前言），结构如下：{"schema":"vision.prototype-summary/v1","sections":[{"key":"page","title":"页面名","lines":[]},{"key":"navigation","title":"导航","lines":[]},{"key":"fields","title":"字段清单","lines":[]},{"key":"actions","title":"操作","lines":[]},{"key":"validation","title":"校验提示","lines":[]},{"key":"annotations","title":"需求标注","lines":[]}]}；六节全部给出、顺序不变、lines 均为字符串数组，画面上没有的节 lines 写 ["无"]：①page=标题、面包屑或导航高亮指示的页面名称；②navigation=可见的菜单、页签、按钮组及其指向；③fields=输入框、下拉、开关等表单项逐条列出（标签名、可见占位或默认值、必填标记）；④actions=提交、查询、导入、删除等可执行动作；⑤validation=画面上出现的校验文案、提示气泡、红字错误；⑥annotations=画面上以编号开头的需求或规则说明行（例如 REQ-I01：……）逐条原样转录，编号、标点与正文一字不改，不得概括、合并或省略其中任何一条，每行一个 lines 元素。只描述画面可见内容，模糊处用【不可辨】占位，严禁编造；除⑥需求标注（key=annotations）的编号说明行外，不要逐字转录整页文字。$$,
 2, 0)
ON CONFLICT (name, domain, version) DO NOTHING;
