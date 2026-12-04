-- Migration: shipped default for the catalog answer detail tier.
-- The conversational catalog search always returned the full input schema for
-- every hit. Callers may now ask for names only or names plus a one-line
-- description; this key holds the tier used when the call omits the argument.
-- Shipped value keeps the legacy shape (full schema).

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
VALUES ('ai.tool.catalog-default-detail', 'schema', '系统', 'string', 0,
        '目录检索未指定明细档位时返回的内容（name=只回工具名、desc=附一句话描述、schema=附完整参数，默认 schema；修改后下一次检索即生效）')
ON CONFLICT (config_key) DO NOTHING;
