-- Migration: shipped defaults for the FC assembly read window.
-- One generation turn asks for the same project assembly on every tool round;
-- this window lets the turn reuse one read while a catalog edit still reaches
-- the next turn through the revision stamped on each assembled row.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
VALUES
  ('ai.tool.catalog-cache-ttl-seconds', '60', '系统', 'int', 0,
   '工具装配读取结果的可复用秒数（默认 60；窗口内重复读取直接用上次结果，工具目录有改动时下一次读取即更新）'),
  ('ai.tool.catalog-cache-max-entries', '200', '系统', 'int', 0,
   '装配读取缓存最多保留的项目与成员组合数（默认 200；超出后先淘汰最久未用的组合）')
ON CONFLICT (config_key) DO NOTHING;
