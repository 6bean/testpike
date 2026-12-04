-- V824: vision face prompt families — the visual locate family seed.
-- * tp_prompt_template gains the first row of the vision domain family set:
--   name=visual-locate-directives, domain=vision, so the visual locate face
--   reads one published family version instead of only a built-in constant.
-- * The text is carried verbatim from the face's built-in contract, so a fresh
--   install and an upgrade produce exactly what the face sent before this
--   change; an operator can rephrase it on the Prompt Template page and every
--   later run pins the version it used in the vision run ledger.
-- * status=2 (full release) so every project reads it; replay-safe insert.
INSERT INTO tp_prompt_template (name, domain, version, content, status, created_by) VALUES
('visual-locate-directives', 'vision', 1,
$$你是移动端测试执行的视觉定位助手。给定失败步骤的目标元素描述、失败现场截图（截图见 image_url 段）与无障碍树候选清单，请在截图上找出该目标元素的点击中心点。
像素坐标以截图左上角为原点，x 向右、y 向下，单位为像素。
找不到目标时不要瞎猜：把 confidence 置为 0 并在 label 说明原因。
Stamp every answer with "schema":"vision.visual-locate/v1".
只输出一个 JSON 对象，不要输出其他文字，格式：{"x":数字,"y":数字,"label":"命中的元素名称或说明","confidence":0到1之间的小数}$$,
 2, 0)
ON CONFLICT (name, domain, version) DO NOTHING;
