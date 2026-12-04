-- Read-only trace search budgets. The tool scans a bounded list of recent
-- process rows and returns a bounded preview list; both caps are hot-updatable
-- so a large project can raise them without a redeploy.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description)
VALUES
    ('trace.search.max-rows', '50', '系统', 'int', 0, 'Process search returns at most this many records per call (default 50, upper limit 200); the returned preview is the first 400 characters of each record'), -- no-cjk-keep: config group value is business display data (existing seed convention)
    ('trace.search.scan-rows', '400', '系统', 'int', 0, 'Process search scans at most this many recent candidate rows per call (default 400, upper limit 4000); raise it to reach older history inside the look-back window') -- no-cjk-keep: config group value is business display data (existing seed convention)
ON CONFLICT (config_key) DO NOTHING;
