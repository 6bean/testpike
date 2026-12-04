-- Migration V834: the survey dialog's request method is single-select.
-- A page address answers one request shape, so the earlier wording that told
-- operators to tick several methods (one session per verb) described a flow
-- that no longer exists. This corrects the two translated chapter sections in
-- place; the string replacement is idempotent (a second replay finds nothing
-- to replace).
-- Flyway is not enabled; apply manually, then regenerate db/schema-init.sql.

UPDATE tp_help_doc
SET body_md = replace(body_md,
        '勾选多个请求方法时，「测试」按菜单顺序逐个发送，每个方法的请求与响应在同一条「测试过程」里分段显示。测试只发请求，不建测绘会话、不产生候选元素，可以放心反复调参。',
        '请求方法为单选：一个页面地址只对应一种方法（GET 按只读方式测绘；POST/PUT/PATCH/DELETE 为写型请求，命中生产域名时需要逐次确认）。测试只发请求，不建测绘会话、不产生候选元素，可以放心反复调参。')
WHERE domain_code = 'F' AND lang = 'zh'
  AND title = '页面元素库：Web 定位锚集中建档'
  AND body_md LIKE '%勾选多个请求方法时%';

UPDATE tp_help_doc
SET body_md = replace(body_md, '勾选请求方法', '选择请求方法')
WHERE domain_code = 'F' AND lang = 'zh'
  AND title = '页面元素库：Web 定位锚集中建档'
  AND body_md LIKE '%勾选请求方法%';

UPDATE tp_help_doc
SET body_md = replace(body_md,
        'With several methods ticked, "Test" sends them one after another in menu order, and each method''s request and response is shown as its own segment of the same process. A test only sends requests: no survey session is created and no candidate elements are produced, so you can iterate freely.',
        'The request method is a single choice: one page address answers exactly one method (GET surveys read-only; POST/PUT/PATCH/DELETE send a state-changing request that needs a per-request confirmation on production domains). A test only sends requests: no survey session is created and no candidate elements are produced, so you can iterate freely.')
WHERE domain_code = 'F' AND lang = 'en'
  AND title = 'Page Element Library: centrally record web locator anchors'
  AND body_md LIKE '%With several methods ticked%';

UPDATE tp_help_doc
SET body_md = replace(body_md, 'tick the request methods and add headers', 'pick the request method and add headers')
WHERE domain_code = 'F' AND lang = 'en'
  AND title = 'Page Element Library: centrally record web locator anchors'
  AND body_md LIKE '%tick the request methods and add headers%';
