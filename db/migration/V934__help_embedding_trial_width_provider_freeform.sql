-- Migration V934: the model-access help chapter documents the embedding trial
-- width behavior (the test now sends the dialog's vector dimension on the same
-- wire shape as real ingestion, and a foreign returned width is reported with
-- both numbers) and the free-typed provider name, in both language rows.
-- Guarded by the absence of the new heading so a replay is a zero-write no-op.
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(body_md, '## 常见问题', E'## 向量模型测试与「向量维度」\nEmbedding 模型的「测试连接」和真实入库走同一种请求形态：弹窗里填写的「向量维度」会随测试请求一并发给端点。端点返回的维度与你填写的维度不一致时，测试结果会直接点名两个数值——此时要么把「向量维度」改成端点实际返回的数值，要么更换支持该维度的端点或模型名，再重新点击「测试」。\n维度改动并保存后，历史向量不会自动变形：需要到「知识库台账」页点击「重建向量」全量重灌，新维度才会覆盖旧数据；重灌完成前检索会因维度不符被拒绝，这是防错而非故障。\n「供应商」输入框支持自由填写：下拉里的建议（如 openai、deepseek、qwen、dashscope-compatible、volcengine-ark）只是常见示例，任何 OpenAI 兼容端点按供应商文档填写名称即可接入，不认识的名称不会被系统拒绝。\n\n## 常见问题') || '## 常见问题',
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'E'
  AND sort_no = 1
  AND lang = 'zh'
  AND body_md NOT LIKE '%向量模型测试与「向量维度」%'; -- no-cjk-keep: zh help corpus section text and heading guard

UPDATE tp_help_doc
SET body_md = replace(body_md, '## Frequently asked questions', E'## The embedding trial and the vector dimension\nThe embedding model''s \"Test connection\" sends exactly the same request shape as real ingestion: the \"Embedding Dimension\" you entered in the dialog travels with the trial request to the endpoint. When the endpoint answers with a different width than the one you entered, the result names both numbers — set \"Embedding Dimension\" to the width the endpoint actually returns, or switch to an endpoint/model that supports your value, and test again.\nAfter a saved width change, stored vectors do not convert themselves: run \"Rebuild Vectors\" on the \"Knowledge Ledger\" page so every entry is re-ingested at the new width. Until that re-ingest finishes, searches against the old width are refused on purpose — that is the mismatch guard working, not a fault.\nThe \"Provider\" field accepts free text: the suggestions in its dropdown (openai, deepseek, qwen, dashscope-compatible, volcengine-ark and so on) are only examples. Any OpenAI-compatible endpoint works — type the vendor name as documented by the provider and the integration proceeds.\n\n## Frequently asked questions') || '## Frequently asked questions',
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'E'
  AND sort_no = 1
  AND lang = 'en'
  AND body_md NOT LIKE '%The embedding trial and the vector dimension%';
