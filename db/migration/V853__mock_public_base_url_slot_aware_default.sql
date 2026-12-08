-- Migration: clarify the mock.public-base-url seeded default semantics. The
-- V231 literal freezes port 18086, but the mock traffic plane binds
-- MOCK_SERVER_TRAFFIC_PORT from the install env (slot chains, custom
-- deployments), so the stored factory literal now means "uncustomized":
-- while the value equals this shipped literal, serving URLs resolve against
-- this installation's traffic port (shared gate
-- com.sixbean.testpike.common.mock.MockServingAddressDefaults, consumed by
-- the core binding resolver and the admin URL-card bridge). Any
-- operator-customized value (reverse proxy, domain) still wins verbatim.
-- Idempotent guarded UPDATE keyed on config_key; the value column is NOT
-- touched, so no deployment address ever drifts from an operator's choice.
UPDATE tp_sys_config
SET description = 'Mock 数据面对外访问基址：URL 卡与 curl 示例按 {本值}{mock.traffic.base-path}/{空间键} 拼装；保持出厂值时端口跟随本机装机 MOCK_SERVER_TRAFFIC_PORT，非默认端口部署自动指向存活地址；反代/域名部署改本值为对外可达地址（K8 热更，禁硬编码）' -- no-cjk-keep: user-facing config description, shipped in Chinese per the seeded-text convention
WHERE config_key = 'mock.public-base-url'
  AND description IS DISTINCT FROM 'Mock 数据面对外访问基址：URL 卡与 curl 示例按 {本值}{mock.traffic.base-path}/{空间键} 拼装；保持出厂值时端口跟随本机装机 MOCK_SERVER_TRAFFIC_PORT，非默认端口部署自动指向存活地址；反代/域名部署改本值为对外可达地址（K8 热更，禁硬编码）'; -- no-cjk-keep: same seeded literal guard, no rewrite-loop
