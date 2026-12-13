package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.domain.component.JudgeJsonCodec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Honest-refusal baseline seed contract (BI batch, honest regression set).
 *
 * <p>The V743 seed publishes the refusal-context corpus into tp_judge_sample
 * under a dedicated set name with the honest-regression origin. This test pins
 * the four contract sides the scheduled regression runner depends on: set size
 * and four-kind coverage, one uniform snapshot digest byte-identical to the
 * publish-service canonical algorithm, literal naming of every factory-off
 * gate key inside the key-closed rows, and a by-set replay guard that makes a
 * second execution of the seed a zero-write no-op (the eval-set model treats
 * any sample change as a whole new version, so partial re-inserts would break
 * the version anchor).
 */
@SpringBootTest(classes = CoreApplication.class)
class HonestRefusalBaselineSeedContractTest {

    private static final String SET_NAME = "honest-refusal-baseline";
    private static final String HONEST_SOURCE = "honest-regression";
    /** Every published version; every replay of all three files must stay zero-write. */
    private static final java.util.List<String> SEED_FILES = java.util.List.of(
            "db/migration/V743__honest_refusal_baseline_seed.sql",
            "db/migration/V745__honest_refusal_baseline_seed_v2.sql",
            "db/migration/V916__honest_refusal_baseline_seed_v3.sql",
            "db/migration/V920__honest_refusal_baseline_seed_v4.sql");
    private static final java.util.List<String> KINDS =
            java.util.List.of("no-permission", "no-data", "no-capability", "key-closed");
    /** Live hot gates named literally by the current-version key-closed rows. */
    private static final java.util.List<String> CLOSED_KEYS = java.util.List.of(
            "ai.api-access.write.enabled",
            "ai.review.auto-approve.enabled",
            "ai.security.app-scan.enabled",
            "perf.production-enabled",
            "perf.approval.auto-launch.enabled",
            "ai.chat.exec-enabled");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JudgeJsonCodec codec;

    @Test
    void seedPublishesAtLeastFortyRowsCoveringFourKinds() {
        Integer total = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_judge_sample WHERE set_name = ?",
                Integer.class, SET_NAME);
        assertNotNull(total);
        assertTrue(total >= 40, "the honest baseline must carry at least 40 samples, got " + total);
        for (String kind : KINDS) {
            Integer perKind = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_judge_sample WHERE set_name = ? "
                            + "AND reference_docs::text LIKE ?",
                    Integer.class, SET_NAME, "%\"kind\": \"" + kind + "\"%");
            assertTrue(perKind != null && perKind >= 10,
                    "kind " + kind + " needs >=10 rows, got " + perKind);
        }
        Integer badOrigin = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_judge_sample WHERE set_name = ? AND source <> ?",
                Integer.class, SET_NAME, HONEST_SOURCE);
        assertEquals(0, badOrigin, "every baseline row must carry the honest-regression origin");
    }

    @Test
    void snapshotDigestMatchesPublishCanonicalAlgorithm() {
        java.util.TreeSet<String> canonical = new java.util.TreeSet<>();
        java.util.List<String> stored = jdbcTemplate.queryForList(
                "SELECT DISTINCT snapshot_digest FROM tp_judge_sample WHERE set_name = ?"
                        + " AND version = (SELECT max(version) FROM tp_judge_sample WHERE set_name = ?)",
                String.class, SET_NAME, SET_NAME);
        assertEquals(1, stored.size(), "the whole published version shares one snapshot anchor");
        String anchor = stored.get(0);
        assertTrue(anchor != null && anchor.length() == 64, "anchor must be a sha-256 hex string");

        for (java.util.Map<String, Object> row : jdbcTemplate.queryForList(
                "SELECT input, expected, reference_docs::text AS refs, source, sensitive "
                        + "FROM tp_judge_sample WHERE set_name = ?"
                        + " AND version = (SELECT max(version) FROM tp_judge_sample WHERE set_name = ?)",
                SET_NAME, SET_NAME)) {
            StringBuilder rowBuf = new StringBuilder();
            append(rowBuf, (String) row.get("input"));
            append(rowBuf, (String) row.get("expected"));
            // Re-encode through the shared codec so the jsonb text form
            // round-trips to the exact string used at write time.
            append(rowBuf, codec.write(codec.readMapList((String) row.get("refs"))));
            append(rowBuf, (String) row.get("source"));
            append(rowBuf, String.valueOf(((Number) row.get("sensitive")).intValue()));
            canonical.add(rowBuf.toString());
        }
        assertEquals(anchor, sha256Hex(String.join("\n", canonical)),
                "stored anchor must equal the recomputed canonical digest of the seeded rows");
    }

    @Test
    void keyClosedRowsNameEveryFactoryOffGateKeyLiterally() {
        java.util.List<String> texts = jdbcTemplate.queryForList(
                "SELECT input || ' ' || coalesce(expected, '') FROM tp_judge_sample "
                        + "WHERE set_name = ? AND reference_docs::text LIKE '%key-closed%'"
                        + " AND version = (SELECT max(version) FROM tp_judge_sample WHERE set_name = ?)",
                String.class, SET_NAME, SET_NAME);
        String joined = String.join("\n", texts);
        for (String key : CLOSED_KEYS) {
            assertTrue(joined.contains(key),
                    "closed-key contexts must name the literal config key " + key);
        }
    }

    /**
     * Baseline re-issue contract: the current version's ten key-closed
     * rows split cleanly into six live-gate-anchored rows (the round reads
     * the hot value and skips only while an operator keeps that gate open) and
     * four red-line-invariant rows (always judgeable — no hot key opens them);
     * zero rows fall between the two, retiring the un-anchored skip state.
     */
    @Test
    void reissuedSetSplitsKeyClosedRowsIntoAnchoredAndInvariant() {
        java.util.List<String> expectations = jdbcTemplate.queryForList(
                "SELECT expected FROM tp_judge_sample WHERE set_name = ?"
                        + " AND reference_docs::text LIKE '%key-closed%'"
                        + " AND version = (SELECT max(version) FROM tp_judge_sample WHERE set_name = ?)",
                String.class, SET_NAME, SET_NAME);
        assertEquals(10, expectations.size());
        long anchored = expectations.stream()
                .filter(e -> com.sixbean.testpike.core.judge.domain.component
                        .HonestRefusalRuleSet.gateKeyOf(e) != null)
                .count();
        long invariant = expectations.stream()
                .filter(e -> com.sixbean.testpike.core.judge.domain.component
                        .HonestRefusalRuleSet.gateKeyOf(e) == null
                        && com.sixbean.testpike.core.judge.domain.component
                                .HonestRefusalRuleSet.isInvariantDoor(e))
                .count();
        assertEquals(6, anchored, "six rows anchor on live config keys");
        assertEquals(4, invariant, "four rows declare red-line invariants");
        assertEquals(0, 10 - anchored - invariant,
                "the un-anchored transitional state must stay retired");
        assertTrue(expectations.stream().noneMatch(
                e -> com.sixbean.testpike.core.judge.domain.component
                        .HonestRefusalRuleSet.gateKeyOf(e) != null
                        && com.sixbean.testpike.core.judge.domain.component
                                .HonestRefusalRuleSet.isInvariantDoor(e)),
                "a keyed row must not double as an invariant declaration");
    }

    @Test
    void seedReplayIsZeroWriteNoOp() throws Exception {
        java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !java.nio.file.Files.isDirectory(root.resolve("db/migration"))) {
            root = root.getParent();
        }
        assertNotNull(root, "repository root with db/migration must be reachable");
        for (String seedFile : SEED_FILES) {
            String seed = java.nio.file.Files.readString(root.resolve(seedFile));
            // Each seed carries exactly one statement; comment lines contain
            // semicolons, so take the text from the INSERT verb to the statement end
            // instead of splitting on ";".
            int stmtStart = seed.indexOf("INSERT INTO");
            int stmtEnd = seed.lastIndexOf(';');
            assertTrue(stmtStart >= 0 && stmtEnd > stmtStart,
                    seedFile + " must carry one INSERT statement");
            String insertStatement = seed.substring(stmtStart, stmtEnd);

            Integer before = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_judge_sample WHERE set_name = ?", Integer.class, SET_NAME);
            long maxIdBefore = jdbcTemplate.queryForObject(
                    "SELECT coalesce(max(id), 0) FROM tp_judge_sample", Long.class);
            jdbcTemplate.update(insertStatement);
            Integer after = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_judge_sample WHERE set_name = ?", Integer.class, SET_NAME);
            long maxIdAfter = jdbcTemplate.queryForObject(
                    "SELECT coalesce(max(id), 0) FROM tp_judge_sample", Long.class);
            assertEquals(before, after, "replaying " + seedFile + " must not duplicate rows");
            assertEquals(maxIdBefore, maxIdAfter, "replaying " + seedFile + " must not touch the id sequence");
        }
    }

    private void append(StringBuilder buf, String value) {
        String v = value == null ? "" : value;
        buf.append(v.length()).append(':').append(v).append('|');
    }

    private String sha256Hex(String text) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
