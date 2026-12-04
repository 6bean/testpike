package com.sixbean.testpike.core.cluster.domain.service;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

/**
 * Shared clean-up and enrollment helpers for the upgrade pipeline integration
 * tests: every plan row, step row, queued command, ledger row, token and
 * manifest registered under one operator/remark is removed in the same order
 * across suites, so the fan-out loops live here once.
 */
final class UpgradePipelineFixtures {

    private static final List<String> PLAN_EVENTS = List.of(
            "UPGRADE_STARTED", "CANARY_FAILED", "ROLLBACK_DONE", "BATCH_DONE");

    private UpgradePipelineFixtures() {
    }

    static void deletePlanNotifications(JdbcTemplate jdbcTemplate, String operator) {
        List<Long> planIds = jdbcTemplate.queryForList(
                "SELECT id FROM tp_upgrade_plan WHERE operator = ?", Long.class, operator);
        for (Long id : planIds) {
            for (String event : PLAN_EVENTS) {
                jdbcTemplate.update("DELETE FROM tp_notification WHERE event_type = ?"
                        + " AND dedup_key LIKE ?", event, event + ":" + id + ":%");
            }
        }
    }

    /**
     * Removes every plan, step, queued command, ledger row, enrollment token
     * and manifest registered by one suite, in dependency order.
     */
    static void deletePlanState(JdbcTemplate jdbcTemplate, String operator,
                                String remark, String... versions) {
        deletePlanNotifications(jdbcTemplate, operator);
        jdbcTemplate.update("DELETE FROM tp_upgrade_plan_step WHERE plan_id IN ("
                + "SELECT id FROM tp_upgrade_plan WHERE operator = ?)", operator);
        jdbcTemplate.update("DELETE FROM tp_upgrade_plan WHERE operator = ?", operator);
        jdbcTemplate.update("DELETE FROM tp_cluster_command WHERE operator = ?", operator);
        jdbcTemplate.update("DELETE FROM tp_cluster_component WHERE node_id IN ("
                + "SELECT 'token:' || id FROM tp_cluster_enroll_token WHERE remark = ?)", remark);
        jdbcTemplate.update("DELETE FROM tp_cluster_enroll_token WHERE remark = ?", remark);
        if (versions.length > 0) {
            jdbcTemplate.update("DELETE FROM tp_release_manifest WHERE version = ANY(?)",
                    (Object) versions);
        }
    }

    static long enrollPlatformToken(JdbcTemplate jdbcTemplate, String remark, String digestPadding) {
        String digest = String.format("%016x", System.nanoTime()) + digestPadding.repeat(48);
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_cluster_enroll_token (token_digest, role, max_uses, status,"
                        + " expires_at, remark) VALUES (?, 'platform', 1, 1,"
                        + " now() + interval '2 hours', ?) RETURNING id",
                Long.class, digest, remark);
    }
}
