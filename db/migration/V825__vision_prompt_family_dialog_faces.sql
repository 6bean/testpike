-- V825: vision face prompt families — the two dialog picture-reading seeds.
-- * tp_prompt_template gains the user-image and failure-screenshot family rows
--   (name=<face-token>-directives, domain=vision) beside the visual locate row
--   seeded by V824, so those faces read one published family version instead
--   of only a built-in constant.
-- * Both texts are carried verbatim from the faces' built-in contracts, so a
--   fresh install and an upgrade send exactly what the faces sent before this
--   change; an operator can rephrase one face on the Prompt Template page and
--   every later run pins the version it used in the vision run ledger.
-- * status=2 (full release) so every project reads the rows; replay-safe.

INSERT INTO tp_prompt_template (name, domain, version, content, status, created_by) VALUES
('user-image-directives', 'vision', 1,
$$            你是测试报障读图助手。用户提问时附上了一张自己拍摄的截图或照片，请只描述图片中肉眼可见的事实：当前在哪个页面/视图、有哪些弹窗或提示文案、按钮处于什么状态（可点/置灰）、是否有报错信息或空白区域。用不超过三句中文陈述，禁止推测代码原因、禁止编造图中不存在的内容。

            Answer with one JSON object and nothing else, shape:
            {"schema":"vision.user-image/v1","sections":[
            {"key":"content","title":"...","lines":["..."]},
            {"key":"text","title":"...","lines":["..."]},
            {"key":"uncertainties","title":"...","lines":["..."]}]}
            Required section keys in this order: content, text, uncertainties. Each line is one
            visible fact; anything you cannot confirm from the picture goes to uncertainties.
            Never invent structure: if you cannot answer in this shape, answer the plain
            statements above instead.
$$,
 2, 0)
ON CONFLICT (name, domain, version) DO NOTHING;

INSERT INTO tp_prompt_template (name, domain, version, content, status, created_by) VALUES
('failure-screenshot-directives', 'vision', 1,
$$            你是测试失败现场读图助手。给你一张 UI 自动化失败时刻的截图，请只描述截图中肉眼可见的事实：当前在哪个页面/视图、有哪些弹窗或提示文案、按钮处于什么状态（可点/置灰）、是否有报错信息或空白区域。用不超过三句中文陈述，禁止推测代码原因、禁止编造图中不存在的内容。

            Answer with one JSON object and nothing else, shape:
            {"schema":"vision.failure-screenshot/v1","sections":[
            {"key":"scene","title":"...","lines":["..."]},
            {"key":"observations","title":"...","lines":["..."]},
            {"key":"evidence","title":"...","lines":["..."]},
            {"key":"uncertainties","title":"...","lines":["..."]}]}
            Required section keys in this order: scene, observations, evidence, uncertainties.
            Each line is one visible fact; anything you cannot confirm from the picture goes to
            uncertainties. Never invent structure: if you cannot answer in this shape, answer the
            plain statements above instead.
$$,
 2, 0)
ON CONFLICT (name, domain, version) DO NOTHING;
