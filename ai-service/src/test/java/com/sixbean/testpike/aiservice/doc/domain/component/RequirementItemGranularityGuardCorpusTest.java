package com.sixbean.testpike.aiservice.doc.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the product-side sieve to the same golden corpus the audit gate uses
 * ({@code tools/requirement_granularity_gate.py}): one corpus, two consumers,
 * so the judgement can neither drift apart nor go silent in one direction.
 * The corpus lives on the test classpath because internal bookkeeping docs
 * are excluded from the public snapshot; a working-tree-relative path made
 * this suite unresolvable there.
 */
class RequirementItemGranularityGuardCorpusTest {

    private static final String CORPUS_RESOURCE = "/corpus/requirement-granularity-golden.json";

    @Test
    void everyGoldenCaseLandsOnItsExpectedLayer() throws Exception {
        JsonNode root;
        try (InputStream in = RequirementItemGranularityGuardCorpusTest.class
                .getResourceAsStream(CORPUS_RESOURCE)) {
            assertNotNull(in, "golden corpus missing from test classpath: " + CORPUS_RESOURCE);
            root = new ObjectMapper().readTree(in);
        }
        JsonNode cases = root.path("cases");
        assertTrue(cases.size() >= 12, "golden corpus must carry the four-layer cases, got " + cases.size());

        int checked = 0;
        for (JsonNode one : cases) {
            String expect = one.path("expect").asText();
            RequirementItemGranularityGuard.Layer actual = RequirementItemGranularityGuard.classify(
                    one.path("title").asText(""),
                    one.path("acceptance").asText(""),
                    one.path("chapter").asText(""));
            assertEquals(expect, actual.name().toLowerCase(),
                    "case " + one.path("id").asText() + " judged " + actual + " but corpus expects " + expect);
            checked++;
        }
        assertEquals(cases.size(), checked);
    }

    @Test
    void sieveDropsOnlyCandidatesAndTalliesEachFamily() {
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(row("验证登录页提供图形验证码输入框 captchaInput", "", ""));
        items.add(row("文档须可作为 testPike 平台上传联测的输入件", "", ""));
        items.add(row("校验经营品牌编码字段长度为20", "", ""));
        items.add(row("点击保存后系统提示保存成功并停留在当前页", "", ""));
        items.add(row("登录页提供「登录」按钮，点击后进入工作台", "", ""));

        Map<String, Integer> drops = new HashMap<>();
        List<Map<String, Object>> kept = RequirementItemGranularityGuard.keepBehaviourItems(items, drops);

        assertEquals(2, kept.size(), "only the two action-plus-outcome rows survive");
        assertEquals("click-save", kept.get(0).get("marker"));
        assertEquals("login-journey", kept.get(1).get("marker"));
        assertEquals(Integer.valueOf(1), drops.get("element"));
        assertEquals(Integer.valueOf(1), drops.get("meta"));
        assertEquals(Integer.valueOf(1), drops.get("data_item"));
        assertEquals("element=1, data_item=1, meta=1", RequirementItemGranularityGuard.describeDrops(drops));
    }

    @Test
    void chapterOnlyMovesTextWithoutActionAndOutcome() {
        // A real behaviour filed under a metadata-ish chapter keeps its verdict.
        assertEquals(RequirementItemGranularityGuard.Layer.BEHAVIOR,
                RequirementItemGranularityGuard.classify("保存后系统提示成功", "提示文案为保存成功", "适用范围"));
        // A bare existence sentence under such a chapter moves to meta.
        assertEquals(RequirementItemGranularityGuard.Layer.META,
                RequirementItemGranularityGuard.classify("页面展示品牌列表", "", "术语定义"));
    }

    private Map<String, Object> row(String title, String acceptance, String chapter) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("title", title);
        entry.put("acceptanceCriteria", acceptance);
        entry.put("chapter", chapter);
        entry.put("marker", title.contains("点击保存") ? "click-save"
                : title.contains("登录") && title.contains("点击") ? "login-journey" : "other");
        return entry;
    }
}
