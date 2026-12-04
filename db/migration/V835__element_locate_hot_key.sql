-- Migration: hot knob of the element editor locate test.
-- The read side (WebElementAnchorLocateProbe) falls back to the factory
-- default when the row is absent or out of range, so an unapplied migration
-- narrows capability instead of breaking the door.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('element.locate.max-anchors', '50', '系统', 'int', 0, '「测试定位」一次最多尝试的定位锚条数（默认 50；可设 1~200，保存即生效；超出部分本次不尝试，结果里会说明未尝试条数）')
ON CONFLICT (config_key) DO NOTHING;
