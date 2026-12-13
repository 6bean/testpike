package com.sixbean.testpike.aiservice.doc.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Semantic duplicate detection for requirement points: the merge ring is fed
 * by rules restated under another wording, not only by verbatim title repeats.
 *
 * <p>Pinned behaviours:
 * <ul>
 * <li>with the similarity switch on (factory posture), two rows stating the
 * same rule under different titles land in one cluster;</li>
 * <li>neighbouring rules on different subjects stay apart at the factory
 * cut — a semantic cluster that merged them would delete a requirement;</li>
 * <li>a residual {@code "false"} row on the retired switch cannot resurrect
 * the weaker exact-title grouping — the semantic face is unconditional;</li>
 * <li>the retired key leaves the production source face entirely (reader
 * scan over the module tree, red while any reader survives).</li>
 * <li>the verifier disputes a merged rule that dropped a member's stated
 * content, so the ring can never replace rows with a narrower rule.</li>
 * </ul>
 */
class DocExtractSemanticDedupeTest {

    private static final long DOC_ID = 77L;
    private static final long PROJECT_ID = 33L;
    private static final String TOKEN = "gen-token-semantic-dedupe-001";

    private final DocExtractTestFixtures fixtures =
            new DocExtractTestFixtures(DOC_ID, PROJECT_ID, TOKEN);
    private final CoreGateway coreGateway = fixtures.coreGateway();
    private final DocExtractServiceImpl service = new DocExtractServiceImpl(
            coreGateway, fixtures.llmChain(), fixtures.llmRouter(), new ObjectMapper());

    private static Map<String, Object> row(String title, String criteria) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", title);
        row.put("acceptanceCriteria", criteria);
        row.put("chapter", "第一章");
        row.put("evidence", "锚句");
        return row;
    }

    @SuppressWarnings("unchecked")
    private List<List<Map<String, Object>>> clustersOf(List<Map<String, Object>> rows)
            throws Exception {
        Method method = DocExtractServiceImpl.class
                .getDeclaredMethod("semanticDuplicateClusters", List.class);
        method.setAccessible(true);
        return (List<List<Map<String, Object>>>) method.invoke(service, rows);
    }

    @SuppressWarnings("unchecked")
    private List<String> disputesOf(String draft, String clusterTitle,
            List<Map<String, Object>> cluster) throws Exception {
        Method method = DocExtractServiceImpl.class.getDeclaredMethod(
                "mergeDraftDisputes", String.class, String.class, List.class);
        method.setAccessible(true);
        return (List<String>) method.invoke(service, draft, clusterTitle, cluster);
    }

    private static final String RESTATED_RULE =
            "编辑过程中点击取消，当前修改不落库；页面返回品牌列表页。";

    @Test
    void rewordedRestatementOfOneRuleClustersUnderFactoryPosture() throws Exception {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("验证品牌资料编辑页点击取消不保存并返回品牌列表页", RESTATED_RULE));
        rows.add(row("验证主营品牌资料编辑页点击取消不保存并返回品牌列表页", RESTATED_RULE));

        List<List<Map<String, Object>>> clusters = clustersOf(rows);

        assertEquals(1, clusters.size(),
                "同一规则换标题重述必须进同一个归并候选簇: " + clusters);
        assertEquals(2, clusters.get(0).size());
    }

    @Test
    void neighbouringRulesOnDifferentSubjectsStayApart() throws Exception {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("将生效的品牌渠道数据及与品牌的关联关系同步至数据中台",
                "品牌渠道数据生效后，其数据及与品牌关联关系应同步至数据中台；未同步或同步无效数据验收失败。"));
        rows.add(row("将生效的品牌渠道数据及与品牌的关联关系同步至业财",
                "品牌渠道数据生效后，其数据及与品牌关联关系应同步至业财；未同步或同步无效数据验收失败。"));

        List<List<Map<String, Object>>> clusters = clustersOf(rows);

        assertTrue(clusters.isEmpty(),
                "不同目标系统的两条规则不得被并成一条（合并即丢一条需求点）: " + clusters);
    }

    /** Retirement duty (R87-C): the exact-title fallback face only existed
     *  while the similarity switch could be parked. A stale "false" row on a
     *  retired key must not bring that weaker grouping back — the same
     *  reworded pair still clusters. */
    @Test
    void residualFalseRowStillClustersNearDuplicates() throws Exception {
        when(coreGateway.getSysConfig("ai.doc.merge-similarity.enabled"))
                .thenReturn("false");
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("验证品牌资料编辑页点击取消不保存并返回品牌列表页", RESTATED_RULE));
        rows.add(row("验证主营品牌资料编辑页点击取消不保存并返回品牌列表页", RESTATED_RULE));

        List<List<Map<String, Object>>> clusters = clustersOf(rows);
        assertEquals(1, clusters.size(),
                "a residual false row must not resurrect exact-title grouping: "
                        + clusters);
        assertEquals(2, clusters.get(0).size());
    }

    /** Retirement duty (R87-C): the merge-similarity switch left the code
     *  face entirely — no production source may read or name it any more.
     *  The scan fails while a reader exists and the walk itself is asserted,
     *  so a blind probe never answers "clean". */
    @Test
    void retiredKeyHasNoProductionReader() throws Exception {
        java.nio.file.Path root = java.nio.file.Path.of("src", "main", "java");
        assertTrue(java.nio.file.Files.isDirectory(root),
                "the reader scan must see the module source tree, not judge blind");
        List<String> hits = new ArrayList<>();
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

    @Test
    void verifierDisputesAMergedRuleThatDroppedAMemberRule() throws Exception {
        Map<String, Object> head = row("验证品牌资料编辑页点击取消不保存并返回品牌列表页", RESTATED_RULE);
        Map<String, Object> second = row("验证主营品牌资料编辑页点击取消不保存并返回品牌列表页",
                "保存后列表页按修改时间倒序展示该品牌。");
        List<String> disputes = disputesOf("""
                {"requirements":[{"title":"验证品牌资料编辑页点击取消不保存并返回品牌列表页",\
                "acceptanceCriteria":"编辑过程中点击取消，当前修改不落库；页面返回品牌列表页。",\
                "chapter":"第一章","confidence":0.9,"evidence":"锚句"}]}""",
                "验证品牌资料编辑页点击取消不保存并返回品牌列表页", List.of(head, second));

        assertEquals(1, disputes.size(), "丢了成员规则内容的归并必须被判分歧: " + disputes);
        assertTrue(disputes.get(0).contains("验证主营品牌资料编辑页"),
                "分歧必须点名被丢内容的那条成员: " + disputes.get(0));
    }

    @Test
    void verifierAcceptsAMergedRuleCarryingEveryMemberRule() throws Exception {
        Map<String, Object> head = row("验证品牌资料编辑页点击取消不保存并返回品牌列表页", RESTATED_RULE);
        Map<String, Object> second = row("验证主营品牌资料编辑页点击取消不保存并返回品牌列表页",
                "保存后列表页按修改时间倒序展示该品牌。");
        List<String> disputes = disputesOf("""
                {"requirements":[{"title":"验证品牌资料编辑页点击取消不保存并返回品牌列表页",\
                "acceptanceCriteria":"编辑过程中点击取消，当前修改不落库；页面返回品牌列表页。\
                保存后列表页按修改时间倒序展示该品牌。",\
                "chapter":"第一章","confidence":0.9,"evidence":"锚句"}]}""",
                "验证品牌资料编辑页点击取消不保存并返回品牌列表页", List.of(head, second));

        assertTrue(disputes.isEmpty(), "覆盖全部成员规则的合并应被接受: " + disputes);
    }
}
