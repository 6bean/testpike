package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchItem;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchRequest;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeSearchService;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmEndpointConfig;
import com.sixbean.testpike.aiservice.llm.domain.component.TokenCounter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;


class StyleFewshotBridgeTest {

    private static final long PROJECT_ID = 3L;
    private static final String SWITCH_KEY = "ai.kb.style-fewshot.enabled";

    private final CoreGateway coreGateway = mock(CoreGateway.class);

    private static KnowledgeSearchItem item(long caseId, String sourceType, String title,
                                            String content) {
        return new KnowledgeSearchItem("chunk-" + caseId, caseId, caseId, sourceType,
                title, content, 0.8, 0.9);
    }

    private static void switchOn(CoreGateway gateway) {
        when(gateway.getSysConfig(SWITCH_KEY)).thenReturn("true");
    }

    private StyleFewshotBridge bridge(KnowledgeSearchService search) {
        return new StyleFewshotBridge(search, coreGateway, new TokenCounter(), null);
    }

    private static LlmEndpointConfig endpoint() {
        return new LlmEndpointConfig("openai", "m", "k", "http://localhost:4000/v1",
                LlmEndpointConfig.SOURCE_CONFIG);
    }

    @Test
    void switchOffReturnsEmptySegmentWithZeroRetrievalCalls() {
        AtomicInteger calls = new AtomicInteger();
        when(coreGateway.getSysConfig(SWITCH_KEY)).thenReturn("false");
        StyleFewshotBridge bridge = bridge(request -> {
            calls.incrementAndGet();
            return List.of(item(1L, "TEST_CASE", "t", "正文"));
        });

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertEquals("", segment, "switch-off must inject nothing");
        assertEquals(0, calls.get(), "switch-off must not trigger retrieval at all");
    }

    @Test
    void switchOnInjectsAllThreeHitsWithOptionalWordingHeader() {
        switchOn(coreGateway);
        StyleFewshotBridge bridge = bridge(request -> List.of(
                item(11L, "TEST_CASE", "登录用例", "步骤A正文"),
                item(12L, "TEST_CASE", "退款用例", "步骤B正文"),
                item(13L, "TEST_CASE", "导出用例", "步骤C正文")));

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertTrue(segment.contains("步骤A正文") && segment.contains("步骤B正文")
                && segment.contains("步骤C正文"), "all three hit bodies must be injected in full:\n" + segment); // no-cjk-keep: step body is the CJK corpus fixture
        assertTrue(segment.contains("参考按需") || segment.contains("按需参考"), // no-cjk-keep: optional-usage header wording is the prompt contract under test
                "segment header must carry the optional-usage wording rather than a mandatory directive:\n" + segment);
    }

    @Test
    void nonTestCaseSourcesAreFilteredOutOfTheSegment() {
        switchOn(coreGateway);
        StyleFewshotBridge bridge = bridge(request -> List.of(
                item(21L, "TEST_CASE", "用例", "用例正文KEEP"),
                item(22L, "TEST_SPEC", "规范", "规范正文DROP"),
                item(23L, "STYLE", "风格", "风格正文DROP")));

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertTrue(segment.contains("用例正文KEEP"));
        assertTrue(!segment.contains("规范正文DROP"), "TEST_SPEC rows must stay out of the few-shot segment (cases are the primary source)"); // no-cjk-keep: drop marker is the CJK corpus fixture
        assertTrue(!segment.contains("风格正文DROP"), "STYLE rows must stay out of the few-shot segment too"); // no-cjk-keep: drop marker is the CJK corpus fixture
    }

    @Test
    void moreThanFiveHitsAreTruncatedToTheFirstFive() {
        switchOn(coreGateway);
        StyleFewshotBridge bridge = bridge(request -> List.of(
                item(31L, "TEST_CASE", "t1", "正文31"),
                item(32L, "TEST_CASE", "t2", "正文32"),
                item(33L, "TEST_CASE", "t3", "正文33"),
                item(34L, "TEST_CASE", "t4", "正文34"),
                item(35L, "TEST_CASE", "t5", "正文35"),
                item(36L, "TEST_CASE", "t6", "正文66DROP"),
                item(37L, "TEST_CASE", "t7", "正文77DROP")));

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        for (long id = 31; id <= 35; id++) {
            assertTrue(segment.contains("正文" + id), "top-5 must keep body row " + id); // no-cjk-keep: body prefix is the CJK corpus fixture
        }
        assertTrue(!segment.contains("正文66DROP") && !segment.contains("正文77DROP"), // no-cjk-keep: drop markers are the CJK corpus fixture
                "hits from the 6th onward must be truncated (top-5 cap)");
    }

    @Test
    void retrievalFailureFailsSoftToEmptySegmentWithoutBreakingGeneration() {
        switchOn(coreGateway);
        StyleFewshotBridge bridge = bridge((KnowledgeSearchRequest request) -> {
            throw new IllegalStateException("向量库不可达");
        });

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertEquals("", segment, "retrieval failure degrades to an empty segment (same fail-soft baseline as McpKnowledgeBridge)");
    }

    // ---- piece 3b: revision sample pool consumption (BA ruling 7) ----

    private static RevisionSample corrected(String ai, String human) {
        return new RevisionSample("corrected", ai, human);
    }

    private static RevisionSample deprecated(String ai) {
        return new RevisionSample("deprecated", ai, null);
    }

    private StyleFewshotBridge poolBridge(KnowledgeSearchService search, RevisionSampleReader reader) {
        return new StyleFewshotBridge(search, coreGateway, new TokenCounter(), reader);
    }

    @SuppressWarnings("unchecked")
    private static RevisionSampleReader readerReturning(List<RevisionSample> samples) {
        RevisionSampleReader reader = mock(RevisionSampleReader.class);
        when(reader.recent(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(samples);
        return reader;
    }

    @Test
    void emptyRetrievalStillRendersPoolSamplesWithCorrectedLabel() {
        switchOn(coreGateway);
        StyleFewshotBridge bridge = poolBridge(request -> List.of(),
                readerReturning(List.of(corrected("AI原稿甲", "人工改后乙"))));

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertTrue(!segment.isEmpty(), "the segment must still render when only the pool has samples (both empty is the only bail-out)");
        assertTrue(segment.contains("被修正"), "segment header must carry the corrected label for negative samples:\n" + segment); // no-cjk-keep: corrected label is the prompt contract under test
        assertTrue(segment.contains("AI原稿甲") && segment.contains("人工改后乙"),
                "both sides of a corrected sample must appear:\n" + segment);
    }

    @Test
    void newlyPooledSampleChangesTheInjectedSegmentContent() {
        switchOn(coreGateway);
        KnowledgeSearchService search = request -> List.of(
                item(41L, "TEST_CASE", "登录用例", "风格正文K"));
        String before = poolBridge(search, readerReturning(List.of()))
                .fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());
        String after = poolBridge(search,
                readerReturning(List.of(corrected("池样本入池后新增文本", "人工修订结果"))))
                .fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertTrue(!before.contains("池样本入池后新增文本"), "the segment must not contain pooled text before pooling"); // no-cjk-keep: pool sample body is the CJK corpus fixture
        assertTrue(after.contains("池样本入池后新增文本"), "the segment content must change once the sample is pooled"); // no-cjk-keep: pool sample body is the CJK corpus fixture
        assertTrue(after.contains("风格正文K"), "style references and pooled samples coexist with zero retrieval hits lost"); // no-cjk-keep: style body is the CJK corpus fixture
    }

    @Test
    void deprecatedSampleShowsOnlyTheAiSideWithADeprecationNote() {
        switchOn(coreGateway);
        StyleFewshotBridge bridge = poolBridge(request -> List.of(),
                readerReturning(List.of(deprecated("被弃用的AI产出丙"))));

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertTrue(segment.contains("被弃用的AI产出丙"), "deprecated samples still render the AI side:\n" + segment); // no-cjk-keep: sample body is the CJK corpus fixture
        assertTrue(segment.contains("弃用"), "deprecated samples must carry the deprecation note:\n" + segment); // no-cjk-keep: deprecation note is the prompt contract under test
        assertTrue(!segment.contains("人工修改后"), "with no human_text the modified-side label must not appear:\n" + segment); // no-cjk-keep: modified-side label is the prompt contract under test
    }

    @Test
    void switchOffReadsTheSamplePoolZeroTimes() {
        when(coreGateway.getSysConfig(SWITCH_KEY)).thenReturn("false");
        RevisionSampleReader reader = mock(RevisionSampleReader.class);
        StyleFewshotBridge bridge = poolBridge(request -> List.of(), reader);

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertEquals("", segment, "switch-off must inject nothing");
        org.mockito.Mockito.verifyNoInteractions(reader);
    }

    @Test
    void nullReaderKeepsLegacyBehaviourWithNoPoolSegment() {
        switchOn(coreGateway);
        StyleFewshotBridge bridge = new StyleFewshotBridge(
                request -> List.of(item(42L, "TEST_CASE", "t", "旧路径正文")),
                coreGateway, new TokenCounter(), null);

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertTrue(segment.contains("旧路径正文"), "a null reader keeps the legacy style segment"); // no-cjk-keep: legacy body is the CJK corpus fixture
        assertTrue(!segment.contains("被修正"), "a null reader must not fabricate a pool section"); // no-cjk-keep: corrected label is the prompt contract under test
    }

    @Test
    void poolReaderFailureKeepsTheStyleSegmentFailSoft() {
        switchOn(coreGateway);
        RevisionSampleReader failing = mock(RevisionSampleReader.class);
        when(failing.recent(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new IllegalStateException("库不可达"));
        StyleFewshotBridge bridge = poolBridge(
                request -> List.of(item(43L, "TEST_CASE", "t", "样式正文丁")), failing);

        String segment = bridge.fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertTrue(segment.contains("样式正文丁"), "pool failure must not break style injection (same fail-soft baseline):\n" + segment); // no-cjk-keep: style body is the CJK corpus fixture
    }

    @Test
    void poolAndStyleHitsShareOneBudgetRingAndOverflowDropsThePoolFirst() {
        switchOn(coreGateway);
        KnowledgeSearchService search = request -> List.of(
                item(44L, "TEST_CASE", "t", "样式优先保留戊"));
        List<RevisionSample> pool = List.of(corrected(
                "超预算池文本己己己己己己己己己己己己", "超预算池修订文本庚庚庚庚庚庚庚庚庚庚"));
        TokenCounter counter = new TokenCounter();
        when(coreGateway.getSysConfig(com.sixbean.testpike.aiservice.doc.domain.component
                .ContextBudgetPlanner.BUDGET_CONFIG_KEY)).thenReturn("1000000");
        // Probe the real cost of each family with an unbounded budget first:
        // the BPE token counts then give a deterministic mid-point budget.
        String styleOnly = new StyleFewshotBridge(search, coreGateway, counter,
                readerReturning(List.of())).fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());
        String both = new StyleFewshotBridge(search, coreGateway, counter,
                readerReturning(pool)).fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());
        int styleTokens = counter.countTokens(styleOnly);
        int poolCost = counter.countTokens(both) - styleTokens;
        assertTrue(poolCost > 2, "pooled samples must carry a measurable incremental token cost (fixture precondition)");
        when(coreGateway.getSysConfig(com.sixbean.testpike.aiservice.doc.domain.component
                .ContextBudgetPlanner.BUDGET_CONFIG_KEY))
                .thenReturn(String.valueOf(styleTokens + Math.max(1, poolCost / 2)));

        String segment = new StyleFewshotBridge(search, coreGateway, counter,
                readerReturning(pool)).fewshotSegment(null, PROJECT_ID, "登录需求", endpoint());

        assertTrue(segment.contains("样式优先保留戊"), "style hits rank first and are injected while within budget:\n" + segment); // no-cjk-keep: style body is the CJK corpus fixture
        assertTrue(!segment.contains("超预算池文本己"), "once the shared ring is over budget the whole pool entry is dropped:\n" + segment); // no-cjk-keep: pool body is the CJK corpus fixture
    }
}
