-- Carries the 2026-11-02 factory default flip of the mock AI master switches to
-- databases that were created before that batch. The batch raised the seed
-- literals in place, so existing databases kept the pre-flip value together
-- with the pre-flip description while fresh installs got the new defaults: the
-- upgrade channel for the flip was never released, which this migration closes.
--
-- Idempotency contract (the upgrade command may be replayed on the same database):
--   * the value flip only touches rows still holding BOTH the legacy value and
--     the legacy description. Operator decisions are written through the config
--     console, which updates values but never descriptions, so a row whose
--     description was already realigned is never overwritten
--   * the description alignment uses the IS DISTINCT FROM guard, so a replay
--     after convergence writes zero rows
--   * no other key is touched: the same drift may exist for further keys and is
--     handled by a dedicated sweep batch, not implicitly here

UPDATE tp_sys_config SET config_value = '1'
 WHERE config_key = 'ai.mock.enabled'
   AND config_value = '0'
   AND description = 'Mock 模块 AI 总闸：默认关；与各应用点分开关做与运算，任一关则该应用点不生效'; -- no-cjk-keep: legacy reader-facing zh-CN config copy used as the untouched-default fingerprint

UPDATE tp_sys_config SET description = 'Mock 模块 AI 总闸：默认开；与各应用点分开关做与运算，任一关则该应用点不生效' -- no-cjk-keep: reader-facing zh-CN config copy stored as ledger data
 WHERE config_key = 'ai.mock.enabled'
   AND description IS DISTINCT FROM 'Mock 模块 AI 总闸：默认开；与各应用点分开关做与运算，任一关则该应用点不生效'; -- no-cjk-keep: reader-facing zh-CN config copy stored as ledger data

UPDATE tp_sys_config SET config_value = '1'
 WHERE config_key = 'ai.mock.nl-stub'
   AND config_value = '0'
   AND description = 'A-1 自然语言建 Mock 分开关：默认关；与总闸 ai.mock.enabled 做与运算，任一关则拒绝创建草稿任务（报错说明原因+审计留痕）'; -- no-cjk-keep: legacy reader-facing zh-CN config copy used as the untouched-default fingerprint

UPDATE tp_sys_config SET description = 'A-1 自然语言建 Mock 分开关：默认开；与总闸 ai.mock.enabled 做与运算，任一关则拒绝创建草稿任务（报错说明原因+审计留痕）' -- no-cjk-keep: reader-facing zh-CN config copy stored as ledger data
 WHERE config_key = 'ai.mock.nl-stub'
   AND description IS DISTINCT FROM 'A-1 自然语言建 Mock 分开关：默认开；与总闸 ai.mock.enabled 做与运算，任一关则拒绝创建草稿任务（报错说明原因+审计留痕）'; -- no-cjk-keep: reader-facing zh-CN config copy stored as ledger data
