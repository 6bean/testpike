-- Migration V833: help chapter section for the survey dialog's pre-dispatch
-- test console (R61 same-batch chapter duty, R82 bilingual pair). The survey
-- button now offers "Test" beside "Start survey": it sends the request being
-- edited once, streams every exchange frame inside the dialog and writes no
-- candidate row. The chapter that documents the page element library gains
-- one section per language track.
-- Idempotent replay: guarded by a marker on the chapter body.

UPDATE tp_help_doc
SET body_md = body_md || $hb833zh$
## 先测试再测绘：在弹窗里把请求调通

「测绘此页」弹窗底部有「测试」按钮：它用你当前填写的页面地址、请求方法、请求头、请求体与登录态真实发送一次请求，不采集页面元素、不写入页面元素库，专门用来在发起测绘前确认这组参数能不能用。

1. 在弹窗里填好页面地址，勾选请求方法，按需补请求头、请求体与登录态。
2. 点「测试」。弹窗下方出现「测试过程」，逐步显示请求行、请求头（密钥打码显示长度）、请求体大小、响应状态、响应头与响应体；每条都可以展开看明细。
3. 看最后一行的结论：目标接受（2xx）说明参数可用，直接点「开始测绘」；被拒（4xx/5xx）、超时或不可达时，按结论里的原因与修法改参数，再点「测试」。
4. 改过参数后，弹窗会提示「参数已修改，重新测试」——这时左边的过程还是上一次的，点「测试」才会按新参数重发。
5. 关掉弹窗再打开，底部「历史测试（n）」列出该项目最近的测试记录，点开可回看当时的请求与响应；过程记录超过保留期时会写明保留天数与调整位置。

勾选多个请求方法时，「测试」按菜单顺序逐个发送，每个方法的请求与响应在同一条「测试过程」里分段显示。测试只发请求，不建测绘会话、不产生候选元素，可以放心反复调参。
$hb833zh$
WHERE domain_code = 'F' AND lang = 'zh'
  AND title = '页面元素库：Web 定位锚集中建档'
  AND body_md NOT LIKE '%先测试再测绘%';

UPDATE tp_help_doc
SET body_md = body_md || $hb833en$
## Test before you survey: get the request right inside the dialog

The "Survey this page" dialog has a "Test" button next to "Start survey". It sends the request exactly as you filled it in — page address, request method, headers, body and login state — once. It does not collect page elements and writes nothing to the Page Element Library; its job is to confirm that this set of parameters works before you commit to a survey.

1. Fill in the page address, tick the request methods and add headers, body or a login state as needed.
2. Press "Test". A "Test process" panel appears at the bottom of the dialog and shows, step by step, the request line, request headers (secret values are masked and only their length is shown), request body size, response status, response headers and response body. Each step expands to its full detail.
3. Read the last line. An accepted answer (2xx) means the parameters work — press "Start survey" to collect. A refusal (4xx/5xx), a timeout or an unreachable target names the reason and the next move; adjust the parameters and press "Test" again.
4. After you change anything, the dialog shows "Parameters changed — test again", so the process on screen is never mistaken for the new values.
5. Close and reopen the dialog: the "Test history (n)" entry at the bottom lists this project's recent tests and reopens their request/response records. Records past the retention window explain the retention days and where to change them.

With several methods ticked, "Test" sends them one after another in menu order, and each method's request and response is shown as its own segment of the same process. A test only sends requests: no survey session is created and no candidate elements are produced, so you can iterate freely.
$hb833en$
WHERE domain_code = 'F' AND lang = 'en'
  AND title = 'Page Element Library: centrally record web locator anchors'
  AND body_md NOT LIKE '%Test before you survey%';
