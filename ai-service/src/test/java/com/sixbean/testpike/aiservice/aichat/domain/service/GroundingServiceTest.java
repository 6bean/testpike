package com.sixbean.testpike.aiservice.aichat.domain.service;

import com.sixbean.testpike.aiservice.aichat.domain.component.GroundingKernel;
import com.sixbean.testpike.aiservice.aichat.domain.component.GroundingOutcome;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchItem;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchRequest;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeSearchService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Grounding assembly contract : the
 * dialog answer must stand on real help chapters and knowledge chunks, or
 * honestly say there is nothing to stand on. Pins, in order:
 * <ol>
 * <li>a help chapter whose title shares terms with the question lands as a
 * {@code help} citation carrying its domain anchor;</li>
 * <li>knowledge chunks feed {@code knowledge} citations and the retrieval
 * call keeps the project segment + BUSINESS scene scope (H1 isolation —
 * the dialog never widens the search beyond the asking project);</li>
 * <li>a broken retrieval source degrades fail-soft to the honest zero-hit
 * shape instead of failing the whole turn;</li>
 * <li>the K8 budget keys override the seeded defaults when present.</li>
 * </ol>
 * Infrastructure (core HTTP gateway, vector search service) is mocked at L2
 * per protocol; the live admin→ai-service→core chain is exercised by the L3
 * segment that follows.
 */
class GroundingServiceTest {

    private final CoreGateway gateway = mock(CoreGateway.class);
    private final KnowledgeSearchService searchService = mock(KnowledgeSearchService.class);
    /** Ledger read side (V339 revision column); mocked at L2 as infrastructure. */
    private final org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate ledgerJdbc =
            mock(org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate.class);
    private final GroundingService service =
            new GroundingService(gateway, searchService, ledgerJdbc);

    private static CoreGateway.HelpDocBrief chapter(long id, String domain, String title) {
        return new CoreGateway.HelpDocBrief(id, domain, title, null, 1);
    }

    /** Index rows carry no body; the fetched domain detail does. */
    private static CoreGateway.HelpDocBrief fullChapter(long id, String domain, String title,
                                                        String body) {
        return new CoreGateway.HelpDocBrief(id, domain, title, body, 1);
    }

    @Test
    void helpChapterMatchingTheQuestionBecomesAnchoredCitation() {
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(8, "A", "从需求一键生成结构化用例"),
                chapter(120, "AF", "升级中心：平台版本与一键升级")));
        when(gateway.getHelpDomainChapters("AF")).thenReturn(List.of(
                fullChapter(120, "AF", "升级中心：平台版本与一键升级",
                        "升级中心展示当前平台版本，检测到新版本时先以待确认候选呈现，确认后才能一键升级。")));

        GroundingOutcome outcome = service.assemble(7L, "升级中心检测到新版本后怎么升级");

        assertFalse(outcome.zeroHit());
        assertEquals("help", outcome.citations().get(0).kind());
        assertEquals(120L, outcome.citations().get(0).refId());
        assertEquals("AF", outcome.citations().get(0).domainCode());
        assertTrue(outcome.contextBlock().startsWith("[C1]"), outcome.contextBlock());
    }

    @Test
    void knowledgeChunksFeedCitationsWithinProjectScopeAndBusinessScene() {
        when(gateway.listHelpDocs()).thenReturn(List.of());
        when(searchService.search(any())).thenReturn(List.of(new KnowledgeSearchItem(
                "chunk-1", 77L, 0L, "SPEC", "回滚方案",
                "回滚按反序执行波次，失败时秒级切回旧实例。", 0.81, 0.81)));

        GroundingOutcome outcome = service.assemble(7L, "回滚方案是什么");

        assertEquals(77L, outcome.citations().get(0).refId());
        assertEquals(GroundingKernel.KIND_KNOWLEDGE, outcome.citations().get(0).kind());
        ArgumentCaptor<KnowledgeSearchRequest> request =
                ArgumentCaptor.forClass(KnowledgeSearchRequest.class);
        verify(searchService).search(request.capture());
        assertEquals(7L, request.getValue().projectId());
        assertEquals("BUSINESS", request.getValue().scene());
    }

    /**
     * YJ page-anchor grounding: every chapter of the asking page's help domain
     * enters the pool deterministically (title gate bypassed), so a question
     * like "what does this page do?" cites the page's own chapter even when no
     * title token overlaps. Without an anchor the legacy title-gate shape is
     * byte-identical (zero drift), and an unknown domain code simply pools
     * nothing extra (the write door already refuses dirty values).
     */
    @Test
    void pageDomainChaptersEnterThePoolEvenWhenTitlesShareNoTerms() {
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(120, "AF", "升级中心：平台版本与一键升级"), // no-cjk-keep: zh help-chapter titles reproduced verbatim from the shipped seed corpus
                chapter(12, "E", "大模型接入与用量"))); // no-cjk-keep: zh help-chapter titles reproduced verbatim from the shipped seed corpus
        when(gateway.getHelpDomainChapters("E")).thenReturn(List.of(
                fullChapter(12, "E", "大模型接入与用量", // no-cjk-keep: zh help-chapter title and body reproduced verbatim from the shipped seed corpus
                        "本页登记可用大模型端点与密钥，用量按项目归集展示。"))); // no-cjk-keep: zh help-chapter title and body reproduced verbatim from the shipped seed corpus

        GroundingOutcome outcome = service.assemble(7L, "这个页面是做什么的？", // no-cjk-keep: the reported user question and page title reproduced verbatim (YJ intake anchor)
                true, "E", "大模型配置", null); // no-cjk-keep: the reported user question and page title reproduced verbatim (YJ intake anchor)

        assertTrue(outcome.citations().stream()
                .anyMatch(c -> c.refId() == 12L && "E".equals(c.domainCode())),
                "page-domain chapter must be cited even with zero title overlap");
        assertTrue(outcome.contextBlock().contains("current page"),
                "block must label the page-domain citation honestly");
    }

    @Test
    void missingPageAnchorKeepsTheLegacyTitleGateShape() {
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(120, "AF", "升级中心：平台版本与一键升级"), // no-cjk-keep: zh help-chapter titles reproduced verbatim from the shipped seed corpus
                chapter(12, "E", "大模型接入与用量"))); // no-cjk-keep: zh help-chapter titles reproduced verbatim from the shipped seed corpus

        GroundingOutcome legacy = service.assemble(7L, "这个页面是做什么的？", true); // no-cjk-keep: the reported user question reproduced verbatim (YJ intake anchor)

        assertTrue(legacy.citations().stream().noneMatch(c -> c.refId() == 12L),
                "without an anchor the page domain must not be widened into the pool");
    }

    @Test
    void unknownPageDomainPoolsNothingExtraAndNeverFailsTheTurn() {
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(120, "AF", "升级中心：平台版本与一键升级"))); // no-cjk-keep: zh help-chapter title reproduced verbatim from the shipped seed corpus
        when(gateway.getHelpDomainChapters("ZZ")).thenReturn(List.of());

        GroundingOutcome outcome = service.assemble(7L, "这个页面是做什么的？", // no-cjk-keep: the reported user question and a dirty page title reproduced verbatim
                true, "ZZ", "未知页", null); // no-cjk-keep: the reported user question and a dirty page title reproduced verbatim

        assertFalse(outcome.citations().stream().anyMatch(c -> "ZZ".equals(c.domainCode())));
    }

    /**
     * Locale track: an English ask reads the en index first; a domain with no
     * en chapters falls back to the zh corpus and the citation block names the
     * fallback honestly (never a silent language swap).
     */
    @Test
    void englishTrackFallsBackToChineseChaptersWithAHonestNote() {
        when(gateway.listHelpDocs("en")).thenReturn(List.of());
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(12, "E", "大模型接入与用量"))); // no-cjk-keep: zh help-chapter title reproduced verbatim from the shipped seed corpus
        when(gateway.getHelpDomainChapters("E", "en")).thenReturn(List.of());
        when(gateway.getHelpDomainChapters("E")).thenReturn(List.of(
                fullChapter(12, "E", "大模型接入与用量", // no-cjk-keep: zh help-chapter title and body reproduced verbatim (zh fallback fixture)
                        "本页登记可用大模型端点与密钥。"))); // no-cjk-keep: zh help-chapter title and body reproduced verbatim (zh fallback fixture)

        GroundingOutcome outcome = service.assemble(7L, "what does this page do?",
                true, "E", "LLM Configs", "en");

        assertTrue(outcome.citations().stream().anyMatch(c -> c.refId() == 12L),
                "zh fallback must still ground the answer");
        assertTrue(outcome.contextBlock().contains("zh"),
                "fallback citation must state its language honestly in the block");
    }

    @Test
    void brokenRetrievalDegradesToHonestZeroHitInsteadOfFailingTheTurn() {
        when(gateway.listHelpDocs()).thenThrow(new RuntimeException("core down"));
        when(searchService.search(any())).thenThrow(new RuntimeException("vector store down"));

        GroundingOutcome outcome = service.assemble(7L, "升级中心怎么升级");

        assertTrue(outcome.zeroHit());
        assertTrue(outcome.citations().isEmpty());
        assertEquals("", outcome.contextBlock());
    }

    @Test
    void twoChunksOfTheSameKnowledgeDocCollapseToOneCitation() {
        when(gateway.listHelpDocs()).thenReturn(List.of());
        when(searchService.search(any())).thenReturn(List.of(
                new KnowledgeSearchItem("c1", 55L, 0L, "SPEC", "批次执行手册",
                        "批次执行的第一段。", 0.72, 0.72),
                new KnowledgeSearchItem("c2", 55L, 0L, "SPEC", "批次执行手册",
                        "批次执行的第二段，包含更多批次执行细节。", 0.85, 0.85)));

        GroundingOutcome outcome = service.assemble(7L, "批次执行细节有哪些");

        assertEquals(1, outcome.citations().size());
        assertEquals(55L, outcome.citations().get(0).refId());
    }

    @Test
    void k8BudgetKeysOverrideSeededDefaults() {
        when(gateway.listHelpDocs()).thenReturn(List.of());
        when(gateway.getSysConfig(GroundingService.KEY_MAX_CITATIONS)).thenReturn("1");
        when(gateway.getHelpDomainChapters(anyString())).thenReturn(List.of());
        when(searchService.search(any())).thenReturn(List.of(
                new KnowledgeSearchItem("c1", 11L, 0L, "SPEC", "回滚方案甲", "内容甲。", 0.9, 0.9),
                new KnowledgeSearchItem("c2", 22L, 0L, "SPEC", "回滚方案乙", "内容乙。", 0.8, 0.8)));

        GroundingOutcome outcome = service.assemble(7L, "回滚方案是什么");

        assertEquals(1, outcome.citations().size());
    }

    @Test
    void blankQuestionNeverTouchesTheSources() {
        GroundingOutcome outcome = service.assemble(7L, "   ");

        assertTrue(outcome.zeroHit());
        verify(gateway, never()).listHelpDocs();
        verify(searchService, never()).search(any());
        verify(gateway, never()).getSysConfig(anyString());
    }

    /**
 * Ledger revision rides the citation : knowledge hits are
 * enriched with the ledger's current revision so the cite frame can name
 * which version of the document backed the answer.
 */
    @Test
    void knowledgeCitationsCarryLedgerRevision() {
        when(gateway.listHelpDocs()).thenReturn(List.of());
        when(searchService.search(any())).thenReturn(List.of(new KnowledgeSearchItem(
                "chunk-9", 91L, 0L, "SPEC", "水位告警口径", "上下文水位按 token 计。", 0.9, 0.9)));
        when(ledgerJdbc.queryForList(anyString(),
                any(org.springframework.jdbc.core.namedparam.MapSqlParameterSource.class)))
                .thenReturn(List.of(java.util.Map.of("id", 91L, "revision", 4)));

        GroundingOutcome outcome = service.assemble(7L, "上下文水位怎么算");

        assertEquals(GroundingKernel.KIND_KNOWLEDGE, outcome.citations().get(0).kind());
        assertEquals(4, outcome.citations().get(0).revision(),
                "knowledge citation must carry the ledger revision");
    }

    /**
 * Defect corpus rides the grounding pool as a live source (AO batch
 * S4 : the newest defects of the asking project become
 * {@code defect} citations, and the row's attribution facts (who fixes it,
 * why it was closed) ride only on the manager-only shape — a plain member
 * still cites the defect, just without the responsibility text.
 */
    @Test
    void defectRowsBecomeCitationsAndAttributionStaysManagerOnly() {
        when(gateway.listHelpDocs()).thenReturn(List.of());
        when(searchService.search(any())).thenReturn(List.of());
        when(ledgerJdbc.queryForList(org.mockito.ArgumentMatchers.contains("tp_defect"),
                any(org.springframework.jdbc.core.namedparam.MapSqlParameterSource.class)))
                .thenReturn(List.of(defectRow(3021L, "登录页在并发下超时",
                        "登录接口在 200 并发下平均响应超过 8 秒。", 2, 5, "张三", "重复缺陷关闭")));

        GroundingOutcome asManager = service.assemble(7L, "登录页超时 修复人 关闭原因", true);
        assertEquals("defect", asManager.citations().get(0).kind());
        assertEquals(3021L, asManager.citations().get(0).refId());
        assertTrue(asManager.contextBlock().contains("张三"),
                "the manager view keeps the responsibility fact");

        GroundingOutcome asMember = service.assemble(7L, "登录页超时 修复人 关闭原因", false);
        assertEquals("defect", asMember.citations().get(0).kind(),
                "the defect history itself stays citable for a member");
        assertFalse(asMember.contextBlock().contains("张三"),
                "responsibility facts never reach a member run");
        assertFalse(asMember.contextBlock().contains("重复缺陷关闭"),
                "nor the closing attribution");

        ArgumentCaptor<org.springframework.jdbc.core.namedparam.MapSqlParameterSource> params =
                ArgumentCaptor.forClass(
                        org.springframework.jdbc.core.namedparam.MapSqlParameterSource.class);
        verify(ledgerJdbc, org.mockito.Mockito.atLeastOnce())
                .queryForList(org.mockito.ArgumentMatchers.contains("tp_defect"), params.capture());
        assertEquals(7L, params.getValue().getValue("projectId"),
                "the corpus stays inside the asking project slice (H1)");
    }

    /** A defect-table outage drops that source only — the turn still stands on the others. */
    @Test
    void defectCorpusOutageDegradesFailSoftWithoutFailingTheTurn() {
        when(gateway.listHelpDocs()).thenReturn(List.of(chapter(120, "AF", "升级中心：平台版本与一键升级")));
        when(gateway.getHelpDomainChapters("AF")).thenReturn(List.of(
                fullChapter(120, "AF", "升级中心：平台版本与一键升级",
                        "升级中心展示当前平台版本，检测到新版本时先以待确认候选呈现。")));
        when(searchService.search(any())).thenReturn(List.of());
        when(ledgerJdbc.queryForList(org.mockito.ArgumentMatchers.contains("tp_defect"),
                any(org.springframework.jdbc.core.namedparam.MapSqlParameterSource.class)))
                .thenThrow(new RuntimeException("defect table unreachable"));

        GroundingOutcome outcome = service.assemble(7L, "升级中心检测到新版本后怎么升级", false);

        assertFalse(outcome.zeroHit(), "a broken defect source must not fail the turn");
        assertEquals("help", outcome.citations().get(0).kind());
    }

    /** One tp_defect row as the corpus reader sees it (HashMap allows null attribution columns). */
    private static java.util.Map<String, Object> defectRow(long id, String title, String description,
                                                            int severity, int status,
                                                            String assigneeName, String closedReason) {
        java.util.Map<String, Object> row = new java.util.HashMap<>();
        row.put("id", id);
        row.put("title", title);
        row.put("description", description);
        row.put("severity", severity);
        row.put("status", status);
        row.put("assignee_name", assigneeName);
        row.put("closed_reason", closedReason);
        return row;
    }

    /**
     * Graph material joins the grounding pool (knowledge-graph read door): a
     * question that names a saved object by title cites a {@code graph/...}
     * hit carrying that object's reach line; the K8 depth key reaches the
     * core door as the origin budget.
     */
    @Test
    void graphRowsBecomeCitationsUnderTheGraphFamily() {
        when(gateway.listHelpDocs()).thenReturn(List.of());
        when(searchService.search(any())).thenReturn(List.of());
        when(ledgerJdbc.queryForList(anyString(),
                any(org.springframework.jdbc.core.namedparam.MapSqlParameterSource.class)))
                .thenReturn(List.of());
        when(gateway.graphGroundingRows(org.mockito.ArgumentMatchers.eq(7L),
                anyString(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(
                new com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow(
                        "requirement", 8801L, 7L, "登录页超时重试策略",
                        "波及用例：登录超时用例；历史缺陷：登录页并发超时")));

        GroundingOutcome outcome = service.assemble(7L, "登录页超时重试策略最近影响到什么", false);

        assertFalse(outcome.zeroHit(), "graph material alone must ground the turn");
        assertEquals(GroundingKernel.KIND_GRAPH + "/requirement",
                outcome.citations().get(0).kind());
        assertEquals(8801L, outcome.citations().get(0).refId());
        assertTrue(outcome.contextBlock().contains("波及用例：登录超时用例"),
                "the reach line rides the prompt-side block verbatim");
        verify(gateway).graphGroundingRows(7L, "登录页超时重试策略最近影响到什么", 4);
    }

    /** A core graph-door outage drops only the graph source — help still stands. */
    @Test
    void graphDoorOutageDropsOnlyTheGraphSource() {
        when(gateway.listHelpDocs()).thenReturn(List.of(chapter(120, "AF", "升级中心：平台版本与一键升级")));
        when(gateway.getHelpDomainChapters("AF")).thenReturn(List.of(
                fullChapter(120, "AF", "升级中心：平台版本与一键升级",
                        "升级中心展示当前平台版本，检测到新版本时先以待确认候选呈现。")));
        when(searchService.search(any())).thenReturn(List.of());
        when(ledgerJdbc.queryForList(anyString(),
                any(org.springframework.jdbc.core.namedparam.MapSqlParameterSource.class)))
                .thenReturn(List.of());
        when(gateway.graphGroundingRows(anyLong(), anyString(), org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new RuntimeException("core graph door unreachable"));

        GroundingOutcome outcome = service.assemble(7L, "升级中心检测到新版本后怎么升级", false);

        assertFalse(outcome.zeroHit(), "a broken graph door must not fail the turn");
        assertEquals("help", outcome.citations().get(0).kind());
    }

    // --- notice-noise split (configured state vs real fault) -----------------

    private ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>
            attachCapture() {
        ch.qos.logback.classic.Logger log = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(GroundingService.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        log.addAppender(appender);
        return appender;
    }

    @Test
    void unconfiguredEmbeddingNoticesOnceAsInfoAndNeverWarns() {
        var appender = attachCapture();
        when(gateway.listHelpDocs()).thenReturn(List.of());
        when(searchService.search(any())).thenThrow(new RuntimeException(
                com.sixbean.testpike.aiservice.llm.domain.component
                        .EmbeddingAvailabilityRefusals.MOCK_MODE));
        service.assemble(7L, "升级中心怎么升级");
        service.assemble(7L, "升级中心怎么升级");
        long warns = appender.list.stream()
                .filter(e -> e.getLevel() == ch.qos.logback.classic.Level.WARN
                        && String.valueOf(e.getFormattedMessage()).contains("knowledge")).count();
        long infos = appender.list.stream()
                .filter(e -> e.getLevel() == ch.qos.logback.classic.Level.INFO
                        && String.valueOf(e.getFormattedMessage()).contains("not configured")).count();
        assertEquals(0, warns, "expected-state grounding must not emit per-turn warnings");
        assertEquals(1, infos, "the expected-state notice appears once, then stays quiet");
    }

    @Test
    void transportFailureKeepsWarningEveryRun() {
        var appender = attachCapture();
        when(gateway.listHelpDocs()).thenReturn(List.of());
        when(searchService.search(any())).thenThrow(new RuntimeException("Connection refused"));
        service.assemble(9L, "批次执行细节有哪些"); // no-cjk-keep: zh grounding fixture question reproduced verbatim from the reported-ask corpus
        service.assemble(9L, "批次执行细节有哪些"); // no-cjk-keep: zh grounding fixture question reproduced verbatim from the reported-ask corpus
        long warns = appender.list.stream()
                .filter(e -> e.getLevel() == ch.qos.logback.classic.Level.WARN
                        && String.valueOf(e.getFormattedMessage()).contains("unreachable")).count();
        assertTrue(warns >= 2, "a genuine outage must keep warning per run, got " + warns);
    }

    /**
     * Admission rescue (YJ body channel): a turn whose question shares no
     * term with any chapter title still gets grounded through the chapter
     * bodies — the indexed domains are fetched once and only the chapters
     * whose body overlaps the question enter the pool.
     */
    @Test
    void zeroTitleMatchesRescueChaptersByBodyTerms() {
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(12, "E", "大模型接入与用量"), // no-cjk-keep: zh help-chapter title reproduced verbatim from the shipped seed corpus
                chapter(90, "K", "接口仿真与契约"))); // no-cjk-keep: zh help-chapter title reproduced verbatim from the shipped seed corpus
        when(gateway.getHelpDomainChapters("E")).thenReturn(List.of(
                fullChapter(12, "E", "大模型接入与用量", // no-cjk-keep: zh fixture body carries the rescue-matching terms deliberately
                        "本页登记可用大模型端点，密钥加密保存，用量按项目归集。"))); // no-cjk-keep: zh fixture body carries the rescue-matching terms deliberately
        when(gateway.getHelpDomainChapters("K")).thenReturn(List.of(
                fullChapter(90, "K", "接口仿真与契约", // no-cjk-keep: zh fixture body deliberately shares no term with the ask
                        "在空间工作台导入契约后即可批量仿真返回。"))); // no-cjk-keep: zh fixture body deliberately shares no term with the ask

        GroundingOutcome outcome = service.assemble(7L, "密钥在哪里加密保存", // no-cjk-keep: pronoun-free zh ask that matches only bodies
                true, null, null, null);

        assertTrue(outcome.citations().stream().anyMatch(c -> c.refId() == 12L),
                "a zero-title-match turn must still cite the chapter whose body answers the ask");
        assertTrue(outcome.citations().stream().noneMatch(c -> c.refId() == 90L),
                "only body-overlapping chapters may enter through the rescue");
    }

    /** The rescue pays for itself only when the title gate admitted nothing. */
    @Test
    void titleMatchedTurnsNeverFanOutTheBodyRescue() {
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(8, "A", "从需求一键生成结构化用例"), // no-cjk-keep: zh help-chapter title reproduced verbatim from the shipped seed corpus
                chapter(120, "AF", "升级中心：平台版本与一键升级"))); // no-cjk-keep: zh help-chapter title reproduced verbatim from the shipped seed corpus
        when(gateway.getHelpDomainChapters("AF")).thenReturn(List.of(
                fullChapter(120, "AF", "升级中心：平台版本与一键升级", // no-cjk-keep: zh fixture body mirrors the shipped upgrade chapter opening line
                        "检测到新版本后以待确认候选呈现，确认后才能一键升级。"))); // no-cjk-keep: zh fixture body mirrors the shipped upgrade chapter opening line

        service.assemble(7L, "升级中心检测到新版本后怎么升级"); // no-cjk-keep: zh ask overlapping the chapter title on purpose

        verify(gateway, never()).getHelpDomainChapters("A");
    }

    /** A page anchor already filled the pool: the rescue must not stack onto it. */
    @Test
    void pageDomainPooledTurnsSkipTheBodyRescue() {
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(12, "E", "大模型接入与用量"), // no-cjk-keep: zh help-chapter title reproduced verbatim from the shipped seed corpus
                chapter(90, "K", "接口仿真与契约"))); // no-cjk-keep: zh help-chapter title reproduced verbatim from the shipped seed corpus
        when(gateway.getHelpDomainChapters("E")).thenReturn(List.of(
                fullChapter(12, "E", "大模型接入与用量", // no-cjk-keep: zh fixture body reproduced verbatim from the shipped seed corpus
                        "本页登记可用大模型端点与密钥。"))); // no-cjk-keep: zh fixture body reproduced verbatim from the shipped seed corpus

        GroundingOutcome outcome = service.assemble(7L, "这个页面是做什么的", // no-cjk-keep: reported user question reproduced verbatim (YJ intake anchor)
                true, "E", "大模型配置", null); // no-cjk-keep: page anchor label reproduced verbatim from the shipped menu corpus

        assertTrue(outcome.citations().stream().anyMatch(c -> c.refId() == 12L));
        verify(gateway, never()).getHelpDomainChapters("K");
    }

    /**
     * Rescue budget: five zero-title-match chapters all overlap the ask by
     * one term; only the three lowest-id chapters (stable tie order) reach
     * the pool even though the citation cap was widened to five.
     */
    @Test
    void bodyRescueKeepsOnlyTheBestThreeChapters() {
        when(gateway.listHelpDocs()).thenReturn(List.of(
                chapter(1, "D1", "甲册"), chapter(2, "D2", "乙册"), chapter(3, "D3", "丙册"), // no-cjk-keep: neutral zh fixture titles share no term with the ask
                chapter(4, "D4", "丁册"), chapter(5, "D5", "戊册"))); // no-cjk-keep: neutral zh fixture titles share no term with the ask
        when(gateway.getSysConfig(GroundingService.KEY_MAX_CITATIONS)).thenReturn("5");
        when(gateway.getHelpDomainChapters("D1")).thenReturn(List.of(
                fullChapter(1, "D1", "甲册", "密钥"))); // no-cjk-keep: single rescue-matching term fixture
        when(gateway.getHelpDomainChapters("D2")).thenReturn(List.of(
                fullChapter(2, "D2", "乙册", "密钥"))); // no-cjk-keep: single rescue-matching term fixture
        when(gateway.getHelpDomainChapters("D3")).thenReturn(List.of(
                fullChapter(3, "D3", "丙册", "密钥"))); // no-cjk-keep: single rescue-matching term fixture
        when(gateway.getHelpDomainChapters("D4")).thenReturn(List.of(
                fullChapter(4, "D4", "丁册", "密钥"))); // no-cjk-keep: single rescue-matching term fixture
        when(gateway.getHelpDomainChapters("D5")).thenReturn(List.of(
                fullChapter(5, "D5", "戊册", "密钥"))); // no-cjk-keep: single rescue-matching term fixture

        GroundingOutcome outcome = service.assemble(7L, "密钥在哪里加密保存", // no-cjk-keep: zh ask whose only title-unmatched term rescues bodies
                true, null, null, null);

        List<Long> helpRefs = outcome.citations().stream()
                .filter(c -> "help".equals(c.kind()))
                .map(hit -> hit.refId())
                .toList();
        assertEquals(3, helpRefs.size(), "the rescue pool is capped at three chapters, got " + helpRefs);
        assertTrue(helpRefs.stream().noneMatch(id -> id == 4L || id == 5L),
                "chapters beyond the rescue budget must not be cited, got " + helpRefs);
    }
}
