-- Migration: batch delete ceiling for requirement points.
-- One batch delete of requirement points may carry at most this many ids; a
-- larger selection is refused whole and the refusal names the selected count
-- and this key. Hot-updatable on the System Settings page.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('requirement.batch-delete.max-ids', '200', '系统', 'number', 0,
 'requirement points one batch delete may carry (default 200); an over-limit selection is refused whole')
ON CONFLICT (config_key) DO NOTHING;
