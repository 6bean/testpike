-- Help chapter update for the model-config dialog trial run .
-- The dialog gained a "test" button that probes draft parameters without
-- saving, plus a live result area (request summary, stage timings, sample
-- response, failure reasons with fixes). The behaviour and its help text
-- travel in the same batch.
-- Replay-safe: the WHERE guard matches a phrase that only exists before the
-- first application, so a second run changes nothing.
-- CJK lines below are help-chapter business content (zh-first; the en side is
-- produced once the language column lands with ), not code copy.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md =
      replace(
        replace(
          replace(
            replace(
              body_md,
              '- 连通验证：配置保存时发起一次真实探测，不通当场报错。', -- no-cjk-keep: help chapter content (zh-first seed)
              '- 连通验证：弹窗内可先点「测试」试跑，保存时再发起一次真实探测，不通当场报错。'), -- no-cjk-keep: help chapter content (zh-first seed)
            '3. **验证连通**：保存时系统会真实调用一次该服务，配置错（地址不通、密钥无效、模型名不存在）当场点名原因，不会等到批量任务跑失败才发现。', -- no-cjk-keep: help chapter content (zh-first seed)
            '3. **保存前试跑**：新增或编辑弹窗左下角有「测试」按钮，不用先保存，就对当前填写的 Base URL、模型名称与 API Key 草稿发起一次真实请求；试跑不会写入任何配置。回执区实时显示请求摘要与阶段计时（响应头、首字、完成），通过后给出 tokens 输入/输出计数；未通过时点名原因并给出修法（无法连接、超时、鉴权失败、模型名不存在、供应商限流等）。每人每分钟最多试跑 6 次（可在「系统管理 → 系统配置」调整参数 llm.probe.max-per-minute，取值 1-60，保存后立即生效），单次等待上限 60 秒（同页参数 llm.probe.timeout-seconds，取值 1-600）。编辑态密钥留空时按已保存的旧密钥试跑，屏幕上不会回显密钥原文。'), -- no-cjk-keep: help chapter content (zh-first seed)
          '4. **设置预算**', '5. **设置预算**'), -- no-cjk-keep: help chapter content (zh-first seed)
        '5. **回看用量**', '6. **回看用量**') -- no-cjk-keep: help chapter content (zh-first seed)
      || E'\n- **试跑和保存时的连通验证有什么区别？** 试跑只作用于弹窗里当前填写的草稿、不会写入配置，可以反复用来调参；保存时系统还会按最终配置做一次真实探测，两者都通过才算接入成功。试跑有每分钟次数与单次时限约束，超出会提示稍后重试。', -- no-cjk-keep: help chapter content (zh-first seed)
    updated_at = now()
WHERE domain_code = 'E'
  AND title LIKE '大模型接入、密钥与用量治理%' -- no-cjk-keep: help chapter row selector
  AND body_md NOT LIKE '%保存前试跑%'; -- no-cjk-keep: idempotency marker in chapter text
