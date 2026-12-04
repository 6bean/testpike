package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackItemRow;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackPageView;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackSummary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Golden annotation pack persistence : the pack snapshots a project's
 * in-scope requirements and cases (SAME inclusion predicate as the live
 * listing: deleted = 0 with the retired status excluded) into an append-only
 * versioned pack with a deterministic sha256 digest over the sorted
 * "kind|normalized-title" lines. Rebuilding after an edit never rewrites the
 * previous version — that is what makes a pipeline replay comparable against
 * the exact annotation set it was scored on. The digest normalization reuses
 * the scorer's own title form (GoldenPipelineStatistics.normalize), so the
 * pack and the scorer can never drift into two different "same title" rules.
 * Runs on the real slot DB (strict testing: no mocks); every fixture row is
 * self-inserted under a ut-gold-pack tag and removed by id afterwards
 * (R37: factory tables are never truncated).
 */
@SpringBootTest(classes = CoreApplication.class)
class GoldenPackLedgerTest {

    private static final String TAG = "ut-gold-pack";

    @Autowired
    private GoldenPackLedger ledger;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<Long> projectIds = new ArrayList<>();
    private final List<Long> requirementIds = new ArrayList<>();
    private final List<Long> caseIds = new ArrayList<>();
    private final List<Long> documentIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        if (!projectIds.isEmpty()) {
            String pp = placeholders(projectIds.size());
            jdbc.update("DELETE FROM tp_ai_golden_pack_item WHERE pack_id IN "
                    + "(SELECT id FROM tp_ai_golden_pack WHERE project_id IN (" + pp + "))", projectIds.toArray());
            jdbc.update("DELETE FROM tp_ai_golden_pack WHERE project_id IN (" + pp + ")", projectIds.toArray());
        }
        jdbc.update("DELETE FROM tp_requirement WHERE id IN (" + placeholders(requirementIds.size()) + ")",
                orSentinel(requirementIds));
        jdbc.update("DELETE FROM tp_case_requirement WHERE case_id IN (" + placeholders(caseIds.size()) + ")",
                orSentinel(caseIds));
        jdbc.update("DELETE FROM tp_test_case WHERE id IN (" + placeholders(caseIds.size()) + ")",
                orSentinel(caseIds));
        jdbc.update("DELETE FROM tp_document WHERE id IN (" + placeholders(documentIds.size()) + ")",
                orSentinel(documentIds));
        if (!projectIds.isEmpty()) {
            jdbc.update("DELETE FROM tp_project WHERE id IN (" + placeholders(projectIds.size()) + ")",
                    projectIds.toArray());
        }
    }

    private static String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(Math.max(count, 1), "?"));
    }

    private static Object[] orSentinel(List<Long> ids) {
        return ids.isEmpty() ? new Object[]{-1L} : ids.toArray();
    }

    private long newProject() {
        long stamp = System.nanoTime();
        jdbc.update("INSERT INTO tp_project (name, code) VALUES (?, ?)",
                TAG + "-proj-" + stamp, "ugp" + (stamp % 100000000000L));
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM tp_project", Long.class);
        assertNotNull(id);
        projectIds.add(id);
        return id;
    }

    private long addRequirement(long projectId, String title, int status, int deleted) {
        jdbc.update("INSERT INTO tp_requirement (project_id, source, title, status, deleted) VALUES (?, 3, ?, ?, ?)",
                projectId, title, status, deleted);
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM tp_requirement", Long.class);
        assertNotNull(id);
        requirementIds.add(id);
        return id;
    }

    private long addCase(long projectId, String title, int status, int deleted) {
        jdbc.update("INSERT INTO tp_test_case (case_no, project_id, title, status, deleted) VALUES (?, ?, ?, ?, ?)",
                TAG + "-c" + System.nanoTime(), projectId, title, status, deleted);
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM tp_test_case", Long.class);
        assertNotNull(id);
        caseIds.add(id);
        return id;
    }

    private void addDocument(long projectId) {
        jdbc.update("INSERT INTO tp_document (project_id, name, file_hash) VALUES (?, ?, ?)",
                projectId, TAG + "-doc", HexFormat.of().formatHex(
                        sha256((TAG + "-doc-" + System.nanoTime()).getBytes(StandardCharsets.UTF_8))));
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM tp_document", Long.class);
        assertNotNull(id);
        documentIds.add(id);
    }

    /** Independent oracle for the digest: the exact frozen line form, no reuse of the ledger code. */
    private static String expectedDigest(List<String> kindTitleLines) {
        List<String> sorted = new ArrayList<>(kindTitleLines);
        sorted.sort(String::compareTo);
        return HexFormat.of().formatHex(sha256(String.join("\n", sorted).getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] sha256(byte[] in) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(in);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void buildSnapsInScopeEntriesAndDigestAndRejectsEmptyProject() {
        long emptyProject = newProject();
        assertThrows(ValidationException.class, () -> ledger.build(emptyProject, "基础金样", null),
                "a pack over no gold would be a fake golden set and must be refused");

        long project = newProject();
        long keepReq = addRequirement(project, "登录页 支持（验证码）", 1, 0);
        addRequirement(project, "已废止需求", 3, 0);
        addRequirement(project, "软删需求", 1, 1);
        long keepCase = addCase(project, "校验验证码提交结果", 1, 0);
        addCase(project, "已归档用例", 9, 0);
        addDocument(project);

        GoldenPackSummary first = ledger.build(project, TAG, "首轮金样");
        assertNotNull(first);
        assertEquals(1, first.packVersion());
        assertEquals(1, first.requirementTotal());
        assertEquals(1, first.caseTotal());
        assertEquals(1, first.materialDocumentTotal(), "only this project's material documents are counted");

        String normReq = GoldenPipelineStatistics.normalize("登录页 支持（验证码）");
        String normCase = GoldenPipelineStatistics.normalize("校验验证码提交结果");
        assertFalse(normReq.contains("（"), "digest form must carry the scorer's normalized title");
        String digest = expectedDigest(List.of(
                "case|" + normCase, "requirement|" + normReq));
        assertEquals(digest, first.snapshotDigest());

        List<GoldenPackItemRow> items = ledger.items(first.id());
        assertEquals(2, items.size());
        assertTrue(items.stream().anyMatch(i -> "requirement".equals(i.entryKind())
                && i.sourceId() == keepReq && normReq.equals(i.normalizedTitle())));
        assertTrue(items.stream().anyMatch(i -> "case".equals(i.entryKind())
                && i.sourceId() == keepCase && normCase.equals(i.normalizedTitle())));
    }

    @Test
    void rebuildIsAppendOnlyAndLatestTracksNewestVersion() {
        long project = newProject();
        addRequirement(project, "只读接口鉴权", 1, 0);
        GoldenPackSummary v1 = ledger.build(project, TAG, null);
        String v1Digest = v1.snapshotDigest();

        addRequirement(project, "分页越界防御", 1, 0);
        GoldenPackSummary v2 = ledger.build(project, TAG, "补两条");
        assertEquals(2, v2.packVersion());
        assertEquals(2, v2.requirementTotal());
        assertFalse(v1Digest.equals(v2.snapshotDigest()), "the new entry must move the digest");

        // the frozen v1 row keeps its own digest even though the live tables moved on
        String storedV1 = jdbc.queryForObject(
                "SELECT snapshot_digest FROM tp_ai_golden_pack WHERE project_id = ? AND pack_name = ? AND pack_version = 1",
                String.class, project, TAG);
        assertEquals(v1Digest, storedV1);

        GoldenPackSummary latest = ledger.latest(project, TAG);
        assertNotNull(latest);
        assertEquals(2, latest.packVersion());
        assertNull(ledger.latest(project, "不存在的包名"));
    }

    @Test
    void packsPageFiltersByNameAndClampsOversizedWindow() {
        long project = newProject();
        addRequirement(project, "接口幂等回放", 1, 0);
        ledger.build(project, "A族", null);
        ledger.build(project, "A族", null);
        ledger.build(project, "B族", null);

        GoldenPackPageView all = ledger.packsPage(project, null, 1, 500);
        assertEquals(200, all.pageSize(), "oversized requests clamp to the bounded window, never a silent truncation");
        assertEquals(3, all.total());
        assertEquals("A族", all.rows().get(0).packName(), "newest-first: the second A build leads its family");
        assertEquals(2, all.rows().get(0).packVersion());

        GoldenPackPageView onlyB = ledger.packsPage(project, "B族", 1, 10);
        assertEquals(1, onlyB.total());
        assertEquals("B族", onlyB.rows().get(0).packName());
    }

    @Test
    void buildRejectsBlankOrOversizedPackName() {
        long project = newProject();
        addRequirement(project, "名称校验", 1, 0);
        assertThrows(ValidationException.class, () -> ledger.build(project, "   ", null));
        assertThrows(ValidationException.class, () -> ledger.build(project, "长".repeat(121), null));
    }
}
