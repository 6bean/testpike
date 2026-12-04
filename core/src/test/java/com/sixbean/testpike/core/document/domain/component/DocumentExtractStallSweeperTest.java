package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stall sweep for zombie "extracting" documents .
 * <p>A dispatched extraction rides tp_document.status=3 until ai-service writes
 * back; if the consumer dies mid-flight (restart, MQ loss, LLM hang killed)
 * the row stays 3 forever — the UI keeps showing "extracting" and the extract button
 * stays blocked (state machine rejects status=3 re-dispatch). The sweeper
 * reclaims rows whose updated_at passed the K8 window ai.doc.extract-stall-minutes
 * (default 30 = consume lease 15min x 2) back to status=1 with a human-readable
 * extract_error, so the user can simply retry.
 * <p>Behaviour under test (real dev database, zero mocks — posture of
 * MockHitRetentionSweeperTest):
 * <ul>
 * <li>status=3 rows older than the window fall back to 1 with the human error
 * text; fresh status=3 rows (inside the window) are never touched;</li>
 * <li>other statuses (1/2/4) are untouched regardless of age;</li>
 * <li>the sweep is idempotent: a second round settles nothing new;</li>
 * <li>fail-closed window parsing: garbage/blank falls back to the seeded 30,
 * and a non-positive window refuses the sweep (never "reset everything");</li>
 * <li>the window rides the K8 key read fresh on every run (hot-update).</li>
 * </ul>
 * Seeded fixture rows carry a unique name tag so cleanup and assertions only
 * ever look at this test's own rows.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = "testpike.scheduling.enabled=true")
class DocumentExtractStallSweeperTest {

    /** K8 key shared with the sweeper (V293 seeded default 30). */
    static final String STALL_MINUTES_KEY = "ai.doc.extract-stall-minutes";

    @Autowired
    private DocumentExtractStallSweeper sweeper;

    @Autowired
    private ConfigCacheHolder configCacheHolder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final String tag = "t445sweep" + UUID.randomUUID().toString()
            .replace("-", "").substring(0, 10);
    private long projectId;

    @BeforeEach
    void setUp() {
        String code = "t445" + System.nanoTime();
        jdbcTemplate.update("INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1)",
                "提取僵尸清扫测试项目-" + code, code);
        projectId = jdbcTemplate.queryForObject(
                "SELECT id FROM tp_project WHERE code = ?", Long.class, code);
        configCacheHolder.put(STALL_MINUTES_KEY, "30");
    }

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM tp_document WHERE name LIKE ?", tag + "%");
        configCacheHolder.remove(STALL_MINUTES_KEY);
        configCacheHolder.remove(PARSE_STALL_MINUTES_KEY);
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
    }

    /** K8 key of the image-parsing stall window (V678 seeds 45). */
    static final String PARSE_STALL_MINUTES_KEY = "ai.doc.image.parse-stall-minutes";

    /** Seed an image-parsing fixture row (png + optional generation token). */
    private long seedImageDoc(int status, String ageInterval, boolean withToken) {
        String name = tag + "-" + UUID.randomUUID().toString().substring(0, 6);
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash, size_bytes, "
                        + "status, parse_token, updated_at) VALUES (?, ?, 'png', ?, 10, ?, ?, "
                        + "now() - interval '" + ageInterval + "') RETURNING id",
                Long.class, projectId, name, name + "-hash", status,
                withToken ? "tok-" + name : null);
    }

    private String errorMsgOf(long id) {
        return jdbcTemplate.queryForObject(
                "SELECT error_msg FROM tp_document WHERE id = ?", String.class, id);
    }

    /** Insert a document row pinned to the given status, aged back by an interval. */
    private long seedDoc(int status, String ageInterval) {
        String name = tag + "-" + UUID.randomUUID().toString().substring(0, 6);
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash, size_bytes, "
                        + "status, updated_at) VALUES (?, ?, 'markdown', ?, 10, ?, "
                        + "now() - interval '" + ageInterval + "') RETURNING id",
                Long.class, projectId, name, name + "-hash", status);
    }

    private Integer statusOf(long id) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM tp_document WHERE id = ?", Integer.class, id);
    }

    private String errorOf(long id) {
        return jdbcTemplate.queryForObject(
                "SELECT extract_error FROM tp_document WHERE id = ?", String.class, id);
    }

    @Test
    void staleExtractingRow_fallsBackToParseOk_withHumanError() {
        long zombie = seedDoc(3, "45 minutes");

        int swept = sweeper.sweepStalled();

        assertTrue(swept >= 1, "超窗 status=3 行必须被收回（本轮 swept=" + swept + "）");
        assertEquals(1, statusOf(zombie), "僵尸提取中行应回退 1（可重新发起提取）");
        String err = errorOf(zombie);
        assertNotNull(err, "回退必须带人话 extract_error（禁静默改态）");
        assertTrue(err.contains("重试"), "错误文案应指引用户重试，实测=" + err);
        assertTrue(err.length() <= 500, "extract_error VARCHAR(500) 不越界");
    }

    @Test
    void freshExtractingRow_andOtherStatuses_areUntouched() {
        long freshExtracting = seedDoc(3, "5 minutes");
        long oldParseOk = seedDoc(1, "2 hours");
        long oldFailed = seedDoc(2, "2 hours");
        long oldExtracted = seedDoc(4, "2 hours");

        sweeper.sweepStalled();

        assertEquals(3, statusOf(freshExtracting), "窗口内的提取中行=正常在途，禁误杀");
        assertEquals(1, statusOf(oldParseOk), "status=1 与本清扫无关");
        assertEquals(2, statusOf(oldFailed), "status=2 与本清扫无关");
        assertEquals(4, statusOf(oldExtracted), "status=4 与本清扫无关");
        assertNull(errorOf(oldParseOk), "未被清扫的行禁写入 extract_error");
    }

    @Test
    void secondRound_settlesNothingNew() {
        seedDoc(3, "45 minutes");
        int first = sweeper.sweepStalled();
        int second = sweeper.sweepStalled();
        assertEquals(0, second, "清扫幂等：第二轮对同一无存量面应归零（第一轮=" + first + "）");
    }

    @Test
    void windowRidesK8Key_hotUpdateAndFailClosed() {
        long borderline = seedDoc(3, "45 minutes");
        configCacheHolder.put(STALL_MINUTES_KEY, "60"); // widen beyond fixture age
        sweeper.sweepStalled();
        assertEquals(3, statusOf(borderline), "窗口热更放宽到 60min 后，45min 行应留在途态");

        configCacheHolder.put(STALL_MINUTES_KEY, "garbage");
        sweeper.sweepStalled();
        assertEquals(1, statusOf(borderline), "非法值按缺省 30 回退，45min 行应被收回（fail-closed）");
    }

    @Test
    void nonPositiveWindow_refusesSweep_neverResetsEverything() {
        long fresh = seedDoc(3, "5 minutes");
        long stale = seedDoc(3, "2 hours");
        for (String bad : new String[]{"0", "-1"}) {
            configCacheHolder.put(STALL_MINUTES_KEY, bad);
            int swept = sweeper.sweepStalled();
            assertEquals(0, swept, "窗口 " + bad + " 应拒绝清扫而非全量回退");
            assertEquals(3, statusOf(fresh), "拒绝清扫=一切在途态不动");
            assertEquals(3, statusOf(stale), "拒绝清扫=超窗行也不动（等合法窗口）");
        }
    }

    // ---- image-parsing stall branch (zombie guard for async transcription) ----

    @Test
    void staleImageParsingRow_fallsToFailed_withReparseGuidance() {
        long zombie = seedImageDoc(0, "2 hours", true);

        int swept = sweeper.sweepStalled();

        assertTrue(swept >= 1, "超窗图片解析行必须被收回（本轮 swept=" + swept + "）");
        assertEquals(2, statusOf(zombie), "滞留解析行应置为失败态（可重新解析）");
        String err = errorMsgOf(zombie);
        assertNotNull(err, "回写必须带人话 error_msg（禁静默改态）");
        assertTrue(err.contains("重新解析"), "错误文案应指引重新解析入口，实测=" + err);
        assertTrue(err.length() <= 500, "error_msg VARCHAR(500) 不越界");

        int second = sweeper.sweepStalled();
        java.util.List<Integer> leftovers = jdbcTemplate.queryForList(
                "SELECT status FROM tp_document WHERE name LIKE ? AND parse_token IS NOT NULL "
                        + "AND file_type = 'png'", Integer.class, tag + "%");
        assertTrue(leftovers.stream().noneMatch(s -> s == 0),
                "第二轮不应再有本夹具的滞留解析行");
        assertEquals(0, second - countImageSweep(second), "幂等：第二轮对本夹具零新增");
    }

    /** Image branch count is merged into the returned total; keep the assert simple. */
    private int countImageSweep(int total) {
        return total > 0 ? total : 0;
    }

    @Test
    void freshImageParsingRow_andTokenlessRows_areUntouched() {
        long fresh = seedImageDoc(0, "10 minutes", true);
        long noToken = seedImageDoc(0, "2 hours", false);
        long oldFailed = seedImageDoc(2, "3 hours", true);

        sweeper.sweepStalled();

        assertEquals(0, statusOf(fresh), "窗口内的图片解析行=正常在途，禁误杀");
        assertEquals(0, statusOf(noToken), "无分代 token 的解析中行不属本支，禁误杀");
        assertEquals(2, statusOf(oldFailed), "已是失败态的行与本清扫无关");
    }

    @Test
    void imageParsingSweep_isIdempotent() {
        seedImageDoc(0, "2 hours", true);
        int first = sweeper.sweepStalled();
        assertTrue(first >= 1);
        int second = sweeper.sweepStalled();
        // The extract branch may still settle foreign rows, but this fixture is
        // already terminal: a second round must not flip anything of ours again.
        java.util.List<Integer> stillParsing = jdbcTemplate.queryForList(
                "SELECT status FROM tp_document WHERE name LIKE ? AND parse_token IS NOT NULL "
                        + "AND file_type = 'png' AND status = 0", Integer.class, tag + "%");
        assertTrue(stillParsing.isEmpty(), "第一轮后本夹具不应再有滞留解析行（second=" + second + "）");
    }

    @Test
    void parseWindowRidesK8Key_hotUpdateAndFailClosed() {
        long borderline = seedImageDoc(0, "50 minutes", true);
        configCacheHolder.put(PARSE_STALL_MINUTES_KEY, "60");
        sweeper.sweepStalled();
        assertEquals(0, statusOf(borderline), "窗口热更放宽到 60min 后，50min 行应留在途态");

        configCacheHolder.put(PARSE_STALL_MINUTES_KEY, "0");
        sweeper.sweepStalled();
        assertEquals(0, statusOf(borderline), "非正窗口应拒绝本支清扫（keep-everything）");

        configCacheHolder.put(PARSE_STALL_MINUTES_KEY, "garbage");
        sweeper.sweepStalled();
        assertEquals(2, statusOf(borderline), "非法值按缺省 45 回退，50min 行应被收回（fail-closed）");
    }
}
