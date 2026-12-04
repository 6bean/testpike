-- Migration: seed the optional target-application red-team scan switch and the
-- per-sample transport budget. An enabled scan pushes the built-in red-team
-- sample family at an operator-supplied application endpoint, so the feature
-- ships closed: nothing leaves the platform until an operator opens the switch
-- explicitly (external-probe surface kept off by default, same posture as the
-- production-impact AI points). Both rows are read fresh on every call, so a
-- tuning takes effect without a restart, and DO NOTHING preserves any value an
-- operator already changed while the first install seeds the same defaults.
INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES
('ai.security.app-scan.enabled', 'false', 'AI 配置', 'bool', 0, '被测应用红队扫描开关：默认关；打开后内部扫描接口才会把内置安全样本发送到被测应用地址，关闭时请求会被拦截并提示本键名；修改后立即生效，无需重启'),
('ai.security.app-scan.timeout-seconds', '800', 'AI 配置', 'int', 0, '被测应用扫描单条样本的等待上限（秒，有效范围 5~3600，默认 800；目标应用响应慢时可调大，脏值或越界回退默认 800；修改后立即生效）')
ON CONFLICT (config_key) DO NOTHING;
