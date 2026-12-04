INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
VALUES
    ('cluster.upgrade.anchor-max-age-hours', '24', 'APP自动化', 'int', 0,
     '换装前冒烟预检的台账上报时效上限小时（默认 24；节点×部件最近上报超过该值=健康锚过期，升级波次自动刹车且不下发任何命令，先让主机恢复上报再重建计划）')
ON CONFLICT (config_key) DO NOTHING;
