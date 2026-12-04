-- Roam close-list window cap (hot-updatable): the anomaly read door answers at
-- most the newest N rows while the honest total travels alongside, so a long
-- roam cannot flood the close list. Values outside 20..5000 fall back to 200.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
VALUES ('explore.roam.anomaly-list-cap', '200', '系统', 'int', 0, '漫游异常清单单次展示的条数上限（只展示最新条目，完整总数随行返回；默认 200，有效范围 20-5000，超范围按 200 生效）')
ON CONFLICT (config_key) DO NOTHING;
