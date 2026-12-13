package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.ExtractionMergeGroup;
import com.sixbean.testpike.core.document.api.dto.ExtractionPreview;
import com.sixbean.testpike.core.document.domain.component.RequirementMergeCandidates;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Near-duplicate requirement groups echoed by the extraction preview.
 * <p>
 * The reviewer needs to see which preview rows restate the same rule before
 * deciding what to adopt. The groups are a candidate list only: no row is
 * dropped, rewritten or folded, and the computation covers the whole
 * generation rather than the current page. The cut uses the shared rule
 * similarity measure (stronger of title and stated rule) so a rule restated
 * under another title still pairs up, while two distinct rules never do.
 * <p>
 * Fixture texts stay in Chinese on purpose: the measure keys on the wording of
 * the requirement corpus, so an English fixture would not exercise it.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class ExtractionPreviewMergeCandidateEchoTest {

    @Autowired
    private DocumentExtractionService extractionService;
    @Autowired
    private DocumentService documentService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long projectId;
    private Long docId;

    @AfterEach
    void cleanUpFixtures() {
        ExtractionPreviewFixtures.cleanDocsFixtures(jdbcTemplate, projectId, docId);
        docId = null;
        projectId = null;
    }

    private static ExtractionItem item(String title, String acceptance) {
        return new ExtractionItem(0, title, acceptance, "订单管理", 0.9, false, null);
    }

    private long preparingDoc() {
        ExtractionPreviewFixtures.Docs docs = ExtractionPreviewFixtures.preparingDoc(
                "merge candidate project", projectService, documentService, jdbcTemplate);
        projectId = docs.projectId();
        docId = docs.docId();
        ExtractionPreviewFixtures.armExtracting(jdbcTemplate, docId, UUID.randomUUID().toString());
        return docId;
    }

    private String liveToken() {
        return jdbcTemplate.query(
                "SELECT extract_token FROM tp_document WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, docId);
    }

    /**
     * Two rows restate the same rule under different titles; a third row is a
     * different rule; a fourth carries no title. Only the pair becomes a
     * group, and every row stays in the preview untouched.
     */
    @Test
    void previewListsNearDuplicateGroupsWithoutDroppingRows() {
        preparingDoc();
        String sharedRule = "同一订单重复提交时系统只创建一个订单并提示已受理"; // no-cjk-keep: CJK requirement corpus fixture
        List<ExtractionItem> items = List.of(
                item("重复提交订单只创建一个订单", sharedRule), // no-cjk-keep: CJK requirement corpus fixture
                item("订单重复提交时只落一单", sharedRule), // no-cjk-keep: CJK requirement corpus fixture
                item("订单金额超过库存上限时禁止提交", "超限时拒绝提交并提示可售数量"), // no-cjk-keep: CJK requirement corpus fixture
                item("", "编号化描述占位句")); // no-cjk-keep: CJK requirement corpus fixture
        extractionService.writeExtractionResult(docId, items, liveToken());

        ExtractionPreview preview = extractionService.extraction(docId, 1, 20);
        assertEquals(4, preview.total(), "a candidate list must never drop a row");
        assertEquals(4, preview.items().size(), "the whole page comes back untouched");
        assertEquals(1, preview.mergeCandidateGroups().size(),
                "only the restated rule pairs up; the distinct rule and the untitled row stay unique");
        ExtractionMergeGroup group = preview.mergeCandidateGroups().get(0);
        assertEquals("重复提交订单只创建一个订单", group.representativeTitle(), // no-cjk-keep: CJK requirement corpus fixture
                "the representative is the earliest row of the group, never a later rewording");
        assertEquals(2, group.memberIds().size(), "both rows of the pair are named");
        assertTrue(group.memberIds().containsAll(List.of(1L, 2L)),
                "member ids follow the preview rows of the same generation");
    }

    /**
     * Retirement duty (R87-C): the merge-similarity switch left the code
     * face entirely — no production source in this module may read or name
     * the retired key any more. The scan fails while a reader exists and the
     * walk itself is asserted, so a blind probe never answers "clean".
     */
    @Test
    void retiredMergeKeyHasNoProductionReader() throws Exception {
        java.nio.file.Path root = java.nio.file.Path.of("src", "main", "java");
        assertTrue(java.nio.file.Files.isDirectory(root),
                "the reader scan must see the module source tree, not judge blind");
        java.util.List<String> hits = new java.util.ArrayList<>();
        try (var walk = java.nio.file.Files.walk(root)) {
            walk.filter(p -> p.toString().endsWith(".java")).forEach(p -> {
                try {
                    if (java.nio.file.Files.readString(p)
                            .contains("ai.doc.merge-similarity.enabled")) {
                        hits.add(p.toString());
                    }
                } catch (java.io.IOException readFailure) {
                    throw new IllegalStateException(readFailure);
                }
            });
        }
        assertTrue(hits.isEmpty(), "retired key is still named on the code face: " + hits);
    }

    /**
     * Component-level cut: the loose cut pairs the reworded rule, a high cut
     * keeps it apart, and a group nobody can name is left out entirely (two
     * untitled rows may restate the same rule, but the reviewer has nothing
     * to pick them by).
     */
    @Test
    void cutRespectsThresholdAndLeavesUnnamedGroupsOut() {
        List<ExtractionItem> rows = List.of(
                item("导出订单列表支持按日期筛选", "导出时按选定日期区间过滤结果"), // no-cjk-keep: CJK requirement corpus fixture
                item("导出订单列表可按日期过滤", "导出时按选定日期区间过滤结果并分页展示"), // no-cjk-keep: CJK requirement corpus fixture
                item("", "无标题但带同一规则"), // no-cjk-keep: CJK requirement corpus fixture
                item("", "无标题但带同一规则")); // no-cjk-keep: CJK requirement corpus fixture

        List<ExtractionMergeGroup> loose = RequirementMergeCandidates.groups(rows, 0.5, 50);
        assertEquals(1, loose.size(), "the reworded rule pairs up at a loose cut");
        assertEquals(2, loose.get(0).memberIds().size(), "both members of the pair are named");
        assertEquals("导出订单列表支持按日期筛选", loose.get(0).representativeTitle(), // no-cjk-keep: CJK requirement corpus fixture
                "the representative is the earliest member that carries a title");

        List<ExtractionMergeGroup> strict = RequirementMergeCandidates.groups(rows, 1.0, 50);
        assertTrue(strict.isEmpty(), "a cut of one admits no rewording at all");
        assertFalse(RequirementMergeCandidates.groups(List.of(), 0.9, 50).iterator().hasNext(),
                "an empty generation reports no candidates");
    }
}
