-- Governance row for the credential-free single-row projection of a model configuration
-- (YK batch, dialog pass-through door). The projected shape carries no key component at all;
-- every other surface of the llm-configs family stays closed by the policy's exclusion list.
--
-- Flyway is not wired in this project: apply manually to the target database (DBA path in
-- production), then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_ai_api_access_governance
    (endpoint_key, scope_verified, reachable, ai_desc, exclude_reason)
VALUES
    ('GET /internal/llm-configs/{id}/projection', 1, 1,
     '单个模型配置行的只读投影：名称、供应商、模型标识、服务地址、类型、prompt 上限、分词族、状态、默认旗标、备注，以及该行为否已配置密钥的布尔值；密钥值不在返回内容中。查询的 id 不存在时返回带页面路径提示的 404。', -- no-cjk-keep: zh seed field value, user-visible catalog description
     NULL)
ON CONFLICT (endpoint_key) DO NOTHING;
