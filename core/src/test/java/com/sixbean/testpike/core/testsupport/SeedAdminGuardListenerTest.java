package com.sixbean.testpike.core.testsupport;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.user.domain.component.UserSeedInitializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;


@SpringBootTest(classes = CoreApplication.class)
class SeedAdminGuardListenerTest {

    /** Every table carrying a foreign key into tp_user; drained and restored together (r1447 triage). */
    private static final String[] USER_REFERENT_TABLES = {
            "tp_user_role", "tp_api_token", "tp_favorite", "tp_notification_pref",
            "tp_delete_request", "tp_perf_approval", "tp_perf_run", "tp_appauto_reservation"};

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationContext applicationContext;

    /**
     * Snapshot tp_user plus every user-referencing tier into guard-owned backup tables and
     * drain them. Draining only the role tier used to fail on the api-token tier (3 rows)
     * and the delete-request tier, leaving the slot database red on every run.
     */
    private void snapshotAndDrainUserTier() {
        jdbcTemplate.execute("DROP TABLE IF EXISTS tp_guard_user_backup");
        jdbcTemplate.execute("CREATE TABLE tp_guard_user_backup AS SELECT * FROM tp_user");
        for (String table : USER_REFERENT_TABLES) {
            jdbcTemplate.execute("DROP TABLE IF EXISTS tp_guard_" + table + "_backup");
            jdbcTemplate.execute("CREATE TABLE tp_guard_" + table + "_backup AS SELECT * FROM " + table);
            jdbcTemplate.execute("DELETE FROM " + table);
        }
        jdbcTemplate.execute("DELETE FROM tp_user");
    }

    /**
     * Drop the guard-rebuilt rows (a fresh admin row collides on the unique username),
     * then replay the exact pre-test rows in FK order: user first, then the children.
     */
    private void restoreUserTier() {
        jdbcTemplate.execute("DELETE FROM tp_user_role");
        jdbcTemplate.execute("DELETE FROM tp_api_token WHERE user_id IN (SELECT id FROM tp_user)");
        jdbcTemplate.execute("DELETE FROM tp_user");
        jdbcTemplate.update("INSERT INTO tp_user OVERRIDING SYSTEM VALUE SELECT * FROM tp_guard_user_backup");
        for (String table : USER_REFERENT_TABLES) {
            jdbcTemplate.update("INSERT INTO " + table
                    + " OVERRIDING SYSTEM VALUE SELECT * FROM tp_guard_" + table + "_backup");
            jdbcTemplate.execute("DROP TABLE tp_guard_" + table + "_backup");
        }
        jdbcTemplate.execute("DROP TABLE tp_guard_user_backup");
    }

    @Test
    void 空表触发守卫重建种子管理员() {
        // The empty-table scenario must not destroy the shipped factory rows
        // (demo accounts, api tokens and delete requests included): drain the whole
        // user tier, fire the guard, then restore byte-identical ids.
        snapshotAndDrainUserTier();
        try {
            assertEquals(0, countUsers(), "前置：表应为空");

            new SeedAdminGuardListener().afterTestClass(TestContextStub.of(applicationContext));

            Integer admin = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_user WHERE username = ? AND deleted = 0",
                    Integer.class, UserSeedInitializer.DEFAULT_ADMIN_USERNAME);
            assertNotNull(admin);
            assertEquals(1, admin, "守卫应重建种子 admin");
            String hash = jdbcTemplate.queryForObject(
                    "SELECT password_hash FROM tp_user WHERE username = 'admin'", String.class);
            assertNotNull(hash, "BCrypt 哈希须写入（否则无法登录）");
        } finally {
            restoreUserTier();
        }
    }

    @Test
    void 表非空守卫不干预已有账号() {
        applicationContext.getBean(UserSeedInitializer.class).ensureSeedAdmin();
        long before = countUsers();
        new SeedAdminGuardListener().afterTestClass(TestContextStub.of(applicationContext));
        assertEquals(before, countUsers(), "非空表守卫不动（幂等）");
    }

    @Test
    void 表非空但admin缺席守卫仍重建() {
        String keeper = "guard_keeper_" + System.nanoTime();
        UserSeedInitializer seed = applicationContext.getBean(UserSeedInitializer.class);
        // Drain the shipped admin through the same tier-safe path: a single-user
        // delete trips the api-token and delete-request foreign keys the shipped
        // admin owns (r1447 triage). The keeper is created after the snapshot so
        // the restore never replays it.
        snapshotAndDrainUserTier();
        try {
            seed.initialize(keeper, "Keeper#Pass1");

            new SeedAdminGuardListener().afterTestClass(TestContextStub.of(applicationContext));

            Integer admin = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_user WHERE username = ? AND deleted = 0",
                    Integer.class, UserSeedInitializer.DEFAULT_ADMIN_USERNAME);
            assertEquals(1, admin, "非空表+admin 缺席=守卫须重建");
        } finally {
            jdbcTemplate.update("DELETE FROM tp_user_role WHERE user_id IN "
                    + "(SELECT id FROM tp_user WHERE username = ?)", keeper);
            jdbcTemplate.update("DELETE FROM tp_user WHERE username = ?", keeper);
            restoreUserTier();
        }
    }

    private long countUsers() {
        Long c = jdbcTemplate.queryForObject("SELECT count(*) FROM tp_user", Long.class);
        return c == null ? 0 : c;
    }
}
