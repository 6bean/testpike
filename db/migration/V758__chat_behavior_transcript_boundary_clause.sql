-- YK batch follow-up (r702 triage, window red B6): the rolling dialog
-- window deliberately carries answer prose only — tool result frames never
-- enter the transcript (design shape, ledger keeps them). Asked to restate a
-- previous tool conclusion, the model introspected on that prose-only history
-- and denied the earlier verified work in a first-person planning voice
-- instead of calling the tool again.
-- The clause teaches the boundary through the published chat-behavior row so
-- it stays operator-tunable and lands on the very next turn (uncached read,
-- same discipline as the rest of the family). Missing/blank published rows
-- keep the built-in conservative fallback (headOrFallback, covered by
-- ChatBehaviorDirectivesTest). Appends only when the marker is absent, so
-- operator rephrasing elsewhere in the row survives and replay is idempotent.
--
-- Flyway is not wired in this project: apply manually to the target database
-- (DBA path in production), then regenerate db/schema-init.sql with
-- tools/ops/gen_schema_init.sh.
UPDATE tp_prompt_template
   SET content = content || E'\n【对话历史边界】平台为对话保留的历史只有问答正文，工具查询结果不会进入历史文本。需要引用之前某一轮的查询结论时，重新调用查询工具核实后再作答；不要根据历史措辞推断、否认或反思之前的查询过程，也不要用回顾自己上一轮做了什么的方式开场，直接给出核实后的事实与依据。', -- no-cjk-keep: published prompt-template clause (dialog behaviour data)
       updated_at = now()
 WHERE name = 'chat-behavior-directives'
   AND domain = 'chat-behavior'
   AND content NOT LIKE '%对话历史边界%'; -- no-cjk-keep: idempotency marker matching the published clause above
