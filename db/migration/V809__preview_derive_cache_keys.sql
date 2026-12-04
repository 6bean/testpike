-- Derived preview values of one extraction generation (review-angle
-- suggestions, asset-layer candidate count, near-duplicate merge groups) are
-- recomputed on every preview poll over the whole item list. The document
-- preview page polls every few seconds, so the walk is cached by document,
-- generation token and content fingerprint; these two keys carry the cache
-- ceiling and its time to live.

INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
    ('ai.doc.preview-derive-cache-max-entries', '64', '系统', 'int', 0, -- no-cjk-keep: zh config group seed (displayed field, existing convention)
     '提取预览派生结果的缓存条数上限（默认 64，允许 1~512）。同一次提取结果查看时会重复计算维度建议、资产层候选计数与近重复合并分组，系统按文档与提取批次缓存这些结果；这里限制同时缓存多少份，超出后最早的一份被移出。改值下一次预览即时生效，无需重启'), -- no-cjk-keep: zh config description seed (displayed field, existing convention)
    ('ai.doc.preview-derive-cache-ttl-seconds', '1800', '系统', 'int', 0, -- no-cjk-keep: zh config group seed (displayed field, existing convention)
     '提取预览派生结果的缓存有效期（秒，默认 1800，允许 60~86400）。超过有效期后下一次预览重新计算并刷新缓存；填 0 表示不缓存、每次预览都重新计算。改值下一次预览即时生效，无需重启') -- no-cjk-keep: zh config description seed (displayed field, existing convention)
ON CONFLICT (config_key) DO NOTHING;
