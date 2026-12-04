-- Migration V770: the API-test help chapter gains the offline re-judge and the
-- insert-as-assertion entries (both languages in one file so neither side can
-- drift). Replay-safe: each side is rewritten only while its marker sentence is
-- still absent.
-- CJK lines below are help-chapter business content (zh-first seed), not code
-- copy; the en twin lives in the same file.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(replace(
        body_md,
        '## 常见问题', -- no-cjk-keep: help chapter heading anchor
        E'8. **复算断言（不重新发送请求）**：右栏展开一次运行后，断言行可以改；点「复算断言」只用这次运行已记录的状态码、头与响应体重新判定，不会再次打到被测系统。提交后结果作为新的一条运行记录出现在「运行历史」里，带「复算」标，方便对照「改一条规则结论会不会变」。响应体里的字段行也可以点「插为断言」，按该行生成一条断言模板追加进编辑区。\n9. **对照历史找变化**：同一接口的多次运行按时间倒序排列，点开任意一条能看到当时的完整交换与逐条断言结论；复算记录与在线运行共用同一份已记录响应，结论口径一致。\n\n## 常见问题'), -- no-cjk-keep: help chapter content (zh-first seed)
        '- **断言红了但接口其实正常？** 断言按你写的规则判，规则本身写错也会红；点开该条响应详情核对返回值形状再改断言。', -- no-cjk-keep: help chapter content (zh-first seed)
        E'- **断言红了但接口其实正常？** 断言按你写的规则判，规则本身写错也会红；点开该条响应详情核对返回值形状，改断言后可以用「复算断言」直接重判这次已记录的响应，不必再发一次请求。\n- **复算和重新运行有什么区别？** 重新运行会把请求再发给被测系统并记录新的响应；复算只拿这次运行已经记录的响应重新判定断言，适合验证规则本身写得对不对。复算结果同样落在运行历史里，带「复算」标。\n- **复算出来的记录为什么和历史里的结论不一样？** 复算按你改过的断言判，改了哪条就只有哪条结论会变；没改的行与在线判定一致。要找回原来的结论，点开那次在线运行的交换数据对照即可。'), -- no-cjk-keep: help chapter content (zh-first seed)
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'T'
  AND sort_no = 1
  AND lang = 'zh' -- no-cjk-keep: help chapter row selector
  AND body_md NOT LIKE '%发起复算%'; -- no-cjk-keep: idempotency marker in chapter text

UPDATE tp_help_doc
SET body_md = replace(replace(replace(
        body_md,
        '## Frequently asked',
        E'7. **Re-judge without resending**: with a run open on the right, the assertion rows are editable. "Re-judge assertions" only replays the recorded status, headers and body, so nothing is sent to the target again. The outcome lands as a new run history row marked as re-judged, and any response field row can be inserted as an assertion template in one click.\n\n## Frequently asked'),
        '- **Why did an assertion fail while the endpoint looks fine?** assertions follow your rules, and a wrong rule fails too. Open the response detail, check the returned shape, then adjust the assertion.',
        E'- **Why did an assertion fail while the endpoint looks fine?** assertions follow your rules, and a wrong rule fails too. Open the response detail, check the returned shape, then adjust the assertion and re-judge the recorded response instead of sending the request again.\n- **What is the difference between re-judging and running again?** Running again sends the request once more and records a fresh response; re-judging re-evaluates the recorded response against your edited rules, which is what you want when checking the rules themselves. Both kinds of records appear in the run history, re-judged ones marked as such.'),
        'The verdict and the history share the same snapshot, so a look-back shows what was true at the time.',
        'The verdict and the history share the same snapshot, so a look-back shows what was true at the time. Re-judging replays that recorded response against your edited rows; the target system is not called again.'),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'T'
  AND sort_no = 1
  AND lang = 'en'
  AND body_md NOT LIKE '%Re-judge without resending%';
