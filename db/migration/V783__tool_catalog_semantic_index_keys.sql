-- Migration: shipped defaults for the catalog semantic index.
-- The tool catalog search ranked hits by literal overlap only; these keys let a
-- capability wording reach a tool whose text shares no literal token. Shipped
-- posture follows the platform rule that model-backed capabilities start on.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
VALUES
  ('ai.tool.catalog-semantic-enabled', '1', '系统', 'int', 0,
   '目录检索的语义匹配开关（1=开启 0=关闭；关闭后只按工具名与关键词匹配，修改后下一次检索即生效）'),
  ('ai.tool.catalog-semantic-floor-pct', '35', '系统', 'int', 0,
   '语义匹配保留的最低相似度（0-100 的百分数，低于该值的工具不进结果，默认 35）'),
  ('ai.tool.catalog-index-ttl-seconds', '300', '系统', 'int', 0,
   '语义索引的有效期秒数（默认 300；过期后下一次检索重建索引）'),
  ('ai.tool.catalog-index-max-entries', '500', '系统', 'int', 0,
   '语义索引最多收录的工具条数（默认 500；超出部分只参与名称与关键词匹配）')
ON CONFLICT (config_key) DO NOTHING;
