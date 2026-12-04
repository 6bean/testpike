-- Extend the AI Quality Overview help chapter (V718) with a reading guide for
-- the document-extraction fidelity tile. The tile aggregates injected tokens
-- over source tokens from the call ledger, so the value can legitimately
-- exceed 100% while the page used to render no basis note — users mistook the
-- reading for a defect. The new section names the three things a reader needs:
-- what the numerator adds up, why it can pass 100%, and where to cross-check a
-- single document. Screen words quoted here are the labels the shipped tiles
-- and the extraction preview actually render.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.
-- Idempotent on replay: the WHERE guard skips rows that already carry the
-- section, so a second run changes nothing.

UPDATE tp_help_doc
SET body_md = regexp_replace(
      body_md,
      '## 常见问题',
      E'## 保真度读数怎么读\n「文档抽取保真率」按调用账汇总。分子是所选范围内每一次提取调用实际注入给模型的 Token 合计（抽取与补漏两类，供应商实测值）：多轮提取时，每轮除了正文还会带上章节骨架、已产出需求点清单等固定内容，相邻轮次重叠的原文段也会被再次注入，这些都计入分子。分母是对应文档原文的 Token 估量合计，只计一次。分子按轮累计、分母只计一次，所以读数可能超过 100%——这是该口径的正常表现，不代表统计错误，也不代表原文内容丢失。\n读数低于 100% 反而更值得留意：它说明相对原文总量，注入给模型的内容占比偏低，可能有章节尚未覆盖，可结合卡片中的「分子 / 分母」行与状态角标判断。\n想核对到具体文档：到侧栏「需求提取」页打开该文档的提取预览，结果上方的「本次提取读取原文」标签会给出这一轮的注入与全文 Token；本页是所有提取调用加总后的账，与单轮预览数字不同属正常（统计范围不同）。\n\n## 常见问题',
      'g'),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'Y'
  AND body_md LIKE '%## 常见问题%'
  AND body_md NOT LIKE '%保真度读数怎么读%';
