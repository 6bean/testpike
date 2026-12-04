package com.sixbean.testpike.aiservice.aichat.domain.service;

import com.sixbean.testpike.aiservice.aichat.domain.component.GroundingHit;
import com.sixbean.testpike.aiservice.aichat.domain.component.GroundingKernel;
import com.sixbean.testpike.aiservice.aichat.domain.component.GroundingOutcome;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchItem;
import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeSearchRequest;
import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeSearchScene;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeSearchService;
import com.sixbean.testpike.common.defect.DefectLabels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Grounding assembly for one dialog turn (AO batch , service-wiring
 * segment): pulls help chapters (over the core internal endpoint via
 * {@link CoreGateway}) and knowledge chunks (same-process G2 search, scene
 * BUSINESS, asking project's segment — H1 isolation never widened by the chat)
 * into one candidate pool, then hands it to {@link GroundingKernel} for
 * ranking, dedup and the honest zero-hit verdict.
 * <p>Failure posture: every source is fail-soft — a core or vector-store
 * outage drops that source's candidates, never the turn. If nothing survives,
 * the outcome is the zero-hit shape and the orchestrator must tell the model
 * it has no grounded material (the answer then says so plainly instead of
 * improvising platform facts).
 * <p>Retrieval-side hit journaling stays inside KnowledgeSearchService
 * ({@code KnowledgeHitRecorder}) — this class records nothing itself, the
 * attribution ledger has exactly one writer.
 */
@Service
public class GroundingService {

    /** Citation budget key (K8, seeded default below; hot-updatable). */
    static final String KEY_MAX_CITATIONS = "ai.chat.grounding.max-citations";
    /** Excerpt window budget key. */
    static final String KEY_EXCERPT_CHARS = "ai.chat.grounding.excerpt-chars";
    /** Relevance floor key. */
    static final String KEY_MIN_SCORE = "ai.chat.grounding.min-score";
    /** Bar between high and weak material relevance . */
    static final String KEY_STRONG_SCORE = "ai.ground.strong-score";
    /** Days after which an untouched material is suspected stale. */
    static final String KEY_STALE_WINDOW_DAYS = "ai.ground.stale-window-days";
    private static final int DEFAULT_STALE_WINDOW_DAYS = 7;
    /** Ranking uplift for chapters of the asking page's own help domain (YJ batch). */
    static final String KEY_PAGE_DOMAIN_BONUS = "ai.ground.page-domain-bonus";
    private static final double DEFAULT_PAGE_DOMAIN_BONUS = 0.5;
    /** Honest block-line qualifiers rendered behind a citation line. */
    static final String PAGE_CHAPTER_NOTE = "current page help chapter";
    static final String PAGE_CHAPTER_FALLBACK_NOTE =
            "current page help chapter, cited in zh (no chapter in the asking language yet)";
    static final String TRACK_FALLBACK_NOTE =
            "cited in zh (no chapter in the asking language yet)";
    /**
     * Sources whose failure is an expected configuration state (no embedding
     * provider / mock replacement) get one informational notice instead of a
     * per-turn warning; keys are "source:projectId" style, one JVM lifetime.
     */
    private final java.util.concurrent.ConcurrentHashMap<String, Boolean> configStateNoticed =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Configured-state reasons thrown by the embedding chain (wording owned by that producer). */
    static boolean isConfigState(String message) {
        return com.sixbean.testpike.aiservice.llm.domain.component
                .EmbeddingAvailabilityRefusals.isConfigState(message);
    }
    /**
 * Defect corpus depth key : how many newest
 * defects of the asking project enter the candidate pool. Hot-updatable —
 * the seeded default below is only the fallback when the key is absent.
 */
    static final String KEY_DEFECT_CANDIDATES = "ai.chat.grounding.defect-candidates";

    /**
     * Graph-origin depth key: how many question-named objects enter the
     * candidate pool. Hot-updatable — the seeded default below is only the
     * fallback when the key is absent.
     */
    static final String KEY_GRAPH_ORIGINS = "ai.chat.grounding.graph-origins";

    private static final int DEFAULT_MAX_CITATIONS = 3;
    private static final int DEFAULT_EXCERPT_CHARS = 160;
    private static final double DEFAULT_MIN_SCORE = 0.05;
    private static final int DEFAULT_DEFECT_CANDIDATES = 8;
    private static final int DEFAULT_GRAPH_ORIGINS = 4;

    /** Chapters whose title overlaps the question worth a detail fetch (bodies are not in the index). */
    private static final int HELP_DETAIL_BUDGET = 4;
    /** Chapters the body-term rescue may add when the title gate admitted none. */
    private static final int HELP_BODY_BUDGET = 3;
    /** Candidate chunks pulled from the vector store before kernel truncation. */
    private static final int KNOWLEDGE_CANDIDATES = 6;

    private static final Logger log = LoggerFactory.getLogger(GroundingService.class);

    private final CoreGateway coreGateway;
    private final KnowledgeSearchService knowledgeSearchService;
    /** Ledger row reader for citation versioning (tp_knowledge_doc.revision). */
    private final org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate ledgerJdbc;
    /** Single-source usage-switch reader for the grounding decision (shared with case-gen). */
    private final com.sixbean.testpike.aiservice.knowledge.domain.component.DocumentUsageSwitchReader usageSwitches;

    public GroundingService(CoreGateway coreGateway,
                            KnowledgeSearchService knowledgeSearchService,
                            org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate ledgerJdbc) {
        this.coreGateway = coreGateway;
        this.knowledgeSearchService = knowledgeSearchService;
        this.ledgerJdbc = ledgerJdbc;
        this.usageSwitches = new com.sixbean.testpike.aiservice.knowledge.domain.component
                .DocumentUsageSwitchReader(ledgerJdbc);
    }

    /** Assemble citations + prompt-side context for one question. */
    public GroundingOutcome assemble(long projectId, String question) {
        // Legacy shape: no role verdict, kernel keeps its exact old behaviour.
        return assemble(projectId, question, true);
    }

    /**
 * Role-aware assembly : the vertical verdict
 * rides the run message (DTO field, admin session face) and is forwarded
 * to the kernel — the single enforcement point of the trim map.
 */
    public GroundingOutcome assemble(long projectId, String question, boolean systemManager) {
        return assemble(projectId, question, systemManager, null, null, null);
    }

    /**
     * Page-anchor assembly : when the asking page carries a
     * help-domain anchor, every chapter of that domain enters the candidate
     * pool deterministically (the title-overlap gate is bypassed) and the K8
     * page-domain bonus ranks it up; the page title additionally widens the
     * lexical channel. The locale track reads the asking language first and
     * falls back to the Chinese corpus, stated honestly on the citation, when
     * the domain has no chapter in that language yet. Null anchor, blank page
     * title and the default language keep the legacy shape byte-for-byte
     * (zero drift).
     */
    public GroundingOutcome assemble(long projectId, String question, boolean systemManager,
                                     String helpDomain, String pageTitle, String locale) {
        if (question == null || question.isBlank()) {
            return GroundingOutcome.none();
        }
        String lang = groundingLang(locale);
        String retrievalText = pageTitle == null || pageTitle.isBlank()
                ? question
                : question + " " + pageTitle.strip();
        List<GroundingHit> candidates = new ArrayList<>();
        candidates.addAll(helpCandidates(retrievalText, lang, helpDomain));
        candidates.addAll(knowledgeCandidates(projectId, question));
        candidates.addAll(defectCandidates(projectId));
        candidates.addAll(graphCandidates(projectId, question));
        return GroundingKernel.assemble(retrievalText, candidates,
                intConfig(KEY_MAX_CITATIONS, DEFAULT_MAX_CITATIONS),
                intConfig(KEY_EXCERPT_CHARS, DEFAULT_EXCERPT_CHARS),
                doubleConfig(KEY_MIN_SCORE, DEFAULT_MIN_SCORE), systemManager,
                doubleConfig(KEY_STRONG_SCORE, com.sixbean.testpike.aiservice.aichat.domain.component
                        .GroundingKernel.DEFAULT_STRONG_SCORE),
                intConfig(KEY_STALE_WINDOW_DAYS, DEFAULT_STALE_WINDOW_DAYS),
                java.time.OffsetDateTime.now());
    }

    /** Help-corpus language track: zh/blank reads the shipped default, anything else names itself. */
    private static String groundingLang(String locale) {
        if (locale == null) {
            return null;
        }
        String tag = locale.strip().toLowerCase(java.util.Locale.ROOT);
        return tag.isEmpty() || tag.startsWith("zh") ? null : tag;
    }

    /**
     * Help chapters ranked purely by title overlap with the question, then
     * detail-fetched (only the top few — the index carries no bodies, and one
     * HTTP call per domain keeps the turn cheap). A chapter whose domain
     * detail is missing falls back to its title-only shape (still citable).
     * When the title gate admits nothing and no page-domain chapter was
     * pooled, {@link #bodyRescue} gives the ask a lexical second channel.
     */
    private List<GroundingHit> helpCandidates(String question, String lang, String helpDomain) {
        List<CoreGateway.HelpDocBrief> index;
        boolean zhTrack = false;
        try {
            index = lang == null ? coreGateway.listHelpDocs() : coreGateway.listHelpDocs(lang);
            if (index.isEmpty() && lang != null) {
                index = coreGateway.listHelpDocs();
                zhTrack = true;
            }
        } catch (RuntimeException e) {
            log.warn("Grounding help index unreachable, no help candidates this run: {}", e.getMessage());
            return List.of();
        }
        Set<String> questionTerms = GroundingKernel.termsOf(question);
        List<CoreGateway.HelpDocBrief> matched = index.stream()
                .filter(doc -> doc.bodyMd() == null || !doc.bodyMd().isBlank())
                .sorted(Comparator.comparingInt(
                        (CoreGateway.HelpDocBrief doc) -> titleOverlap(questionTerms, doc)).reversed())
                .filter(doc -> titleOverlap(questionTerms, doc) > 0)
                .limit(HELP_DETAIL_BUDGET)
                .toList();

        List<GroundingHit> hits = new ArrayList<>();
        int pageAdded = 0;
        for (CoreGateway.HelpDocBrief chapter : matched) {
            boolean fellBack = zhTrack;
            CoreGateway.HelpDocBrief full = chapter;
            if (chapter.bodyMd() == null || chapter.bodyMd().isBlank()) {
                List<CoreGateway.HelpDocBrief> detail = chaptersOfDomain(chapter.domainCode(), lang);
                if (detail.isEmpty() && lang != null) {
                    detail = chaptersOfDomain(chapter.domainCode(), null);
                    fellBack = true;
                }
                full = detail.stream()
                        .filter(d -> d.id() != null && d.id().equals(chapter.id())).findFirst()
                        .orElse(chapter);
            }
            hits.add(toHit(full, 0.0, fellBack ? TRACK_FALLBACK_NOTE : null));
        }
        if (helpDomain != null && !helpDomain.isBlank()) {
            double bonus = doubleConfig(KEY_PAGE_DOMAIN_BONUS, DEFAULT_PAGE_DOMAIN_BONUS);
            boolean fellBack = zhTrack;
            List<CoreGateway.HelpDocBrief> page = chaptersOfDomain(helpDomain, lang);
            if (page.isEmpty() && lang != null) {
                page = chaptersOfDomain(helpDomain, null);
                fellBack = true;
            }
            String note = fellBack ? PAGE_CHAPTER_FALLBACK_NOTE : PAGE_CHAPTER_NOTE;
            for (CoreGateway.HelpDocBrief chapter : page) {
                if (chapter.bodyMd() == null || chapter.bodyMd().isBlank()) {
                    continue;
                }
                hits.add(toHit(chapter, bonus, note));
                pageAdded++;
            }
        }
        if (matched.isEmpty() && pageAdded == 0) {
            hits.addAll(bodyRescue(index, questionTerms, lang, zhTrack));
        }
        return hits;
    }

    /**
     * Body-term rescue (YJ admission channel): when the title gate admitted
     * no chapter and no page-domain chapter was pooled, each indexed domain
     * is fetched once and the chapters whose body shares question terms get
     * a second admission — up to {@code HELP_BODY_BUDGET} of them, best body
     * overlap first with a stable id tie order. This is the lexical channel
     * for pronoun-only asks; the title-gate detail budget is untouched. A
     * failing domain fetch costs that domain, never the turn (fail-soft,
     * same posture as the title gate).
     */
    private List<GroundingHit> bodyRescue(List<CoreGateway.HelpDocBrief> index,
                                          Set<String> questionTerms, String lang, boolean zhTrack) {
        String trackLang = zhTrack ? null : lang;
        List<CoreGateway.HelpDocBrief> pool = new ArrayList<>();
        java.util.Map<Long, Integer> overlapById = new java.util.HashMap<>();
        Set<Long> zhFallbackIds = new LinkedHashSet<>();
        Set<String> fetched = new LinkedHashSet<>();
        for (CoreGateway.HelpDocBrief row : index) {
            String domain = row.domainCode();
            if (domain == null || domain.isBlank() || !fetched.add(domain)) {
                continue;
            }
            List<CoreGateway.HelpDocBrief> chapters = chaptersOfDomain(domain, trackLang);
            boolean languageFallback = false;
            if (chapters.isEmpty() && trackLang != null) {
                chapters = chaptersOfDomain(domain, null);
                languageFallback = true;
            }
            for (CoreGateway.HelpDocBrief chapter : chapters) {
                if (chapter.id() == null || chapter.bodyMd() == null || chapter.bodyMd().isBlank()) {
                    continue;
                }
                int overlap = bodyOverlap(questionTerms, chapter);
                if (overlap <= 0) {
                    continue;
                }
                pool.add(chapter);
                overlapById.put(chapter.id(), overlap);
                if (languageFallback) {
                    zhFallbackIds.add(chapter.id());
                }
            }
        }
        pool.sort(Comparator.comparingInt((CoreGateway.HelpDocBrief c) -> overlapById.get(c.id())).reversed()
                .thenComparing(CoreGateway.HelpDocBrief::id));
        List<GroundingHit> rescued = new ArrayList<>();
        for (CoreGateway.HelpDocBrief chapter : pool.stream().limit(HELP_BODY_BUDGET).toList()) {
            boolean stated = zhTrack || zhFallbackIds.contains(chapter.id());
            rescued.add(toHit(chapter, 0.0, stated ? TRACK_FALLBACK_NOTE : null));
        }
        return rescued;
    }

    /** One domain's chapters on one language track; an unreachable door reads empty, fail-soft. */
    private List<CoreGateway.HelpDocBrief> chaptersOfDomain(String domainCode, String lang) {
        if (domainCode == null || domainCode.isBlank()) {
            return List.of();
        }
        try {
            return lang == null
                    ? coreGateway.getHelpDomainChapters(domainCode)
                    : coreGateway.getHelpDomainChapters(domainCode, lang);
        } catch (RuntimeException e) {
            log.warn("Grounding help domain detail unreachable domain={} {}", domainCode, e.getMessage());
            return List.of();
        }
    }

    /** Knowledge chunks via the same-process G2 service (project segment, BUSINESS scene). */
    private List<GroundingHit> knowledgeCandidates(long projectId, String question) {
        List<KnowledgeSearchItem> items;
        try {
            items = knowledgeSearchService.search(new KnowledgeSearchRequest(projectId,
                    question, KnowledgeSearchScene.BUSINESS.name(), KNOWLEDGE_CANDIDATES, null));
        } catch (RuntimeException e) {
            // Configured-state vs fault split: an absent/mock embedding provider is an
            // expected install state (the feature guidance already reached the operator
            // once), so it logs INFO once per project instead of a WARN line every turn;
            // a genuinely broken retrieval path keeps warning per run.
            if (isConfigState(e.getMessage())) {
                if (configStateNoticed.putIfAbsent("knowledge:" + projectId, Boolean.TRUE) == null) {
                    log.info("Grounding knowledge search is not configured for projectId={} — "
                                    + "no knowledge candidates until an embedding provider is set "
                                    + "(one notice per service run): {}", projectId, e.getMessage());
                }
                return List.of();
            }
            log.warn("Grounding knowledge search unreachable, no knowledge candidates this run projectId={}: {}", projectId, e.getMessage());
            return List.of();
        }
        // Usage-switch routing: documents switched off for grounding never
        // become grounding citations (single-source reader, fail-soft when the
        // ledger is unreachable; chunks with no doc_id stay in the candidate
        // set, matching the case-gen posture).
        items = filterGroundingOptedOut(items);
        List<GroundingHit> hits = new ArrayList<>();
        java.util.Map<Long, KnowledgeLedgerFacts> facts = ledgerFacts(items);
        for (KnowledgeSearchItem item : items == null ? List.<KnowledgeSearchItem>of() : items) {
            long refId = item.docId() == null ? 0L : item.docId();
            KnowledgeLedgerFacts fact = facts.get(refId);
            hits.add(new GroundingHit(GroundingKernel.KIND_KNOWLEDGE, refId, null,
                    item.title(), item.content(), item.score(),
                    fact == null ? null : fact.revision(), false,
                    fact == null ? null : fact.updatedAt(), item.chunkId()));
        }
        return hits;
    }

    /**
     * Drop hits whose ledger document switched off the grounding usage. The
     * decision asks the single-source reader only (no second retrieval chain
     * here); an empty opt-out set returns the same list untouched, keeping the
     * zero-drift posture for default-on documents.
     */
    private List<KnowledgeSearchItem> filterGroundingOptedOut(List<KnowledgeSearchItem> items) {
        if (items == null || items.isEmpty()) {
            return items;
        }
        Set<Long> optedOut = usageSwitches.optedOut(
                items.stream().map(KnowledgeSearchItem::docId)
                        .filter(java.util.Objects::nonNull)
                        .collect(java.util.stream.Collectors.toSet()),
                com.sixbean.testpike.aiservice.knowledge.domain.component
                        .DocumentUsageSwitchReader.COLUMN_USE_IN_GROUNDING);
        if (optedOut.isEmpty()) {
            return items;
        }
        return items.stream()
                .filter(item -> item.docId() == null || !optedOut.contains(item.docId()))
                .toList();
    }

    /**
 * Live defect corpus : the newest defects of the
 * asking project, read straight from {@code tp_defect} so the digital test
 * colleague answers from what actually broke here instead of a re-stated
 * copy (live source = fresh, no second write path, and the project segment is
 * the same H1 boundary every other read uses).
 * <p>Each row is published in up to two shapes of the SAME source row: the
 * plain history shape (title, severity, status, description) everyone in
 * the project may cite, and — only when the row really carries them — an
 * attribution shape that adds who fixes it and why it was closed, flagged
 * manager-only. {@link GroundingKernel} is the only place that decides
 * which shape survives, so this adapter never looks at the role itself.
 * <p>Failure posture matches the other sources: an unreachable defect
 * table costs this source, never the turn.
 */
    private List<GroundingHit> defectCandidates(long projectId) {
        List<java.util.Map<String, Object>> rows;
        try {
            rows = ledgerJdbc.queryForList(DEFECT_CORPUS_SQL,
                    new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                            .addValue("projectId", projectId)
                            .addValue("depth", intConfig(KEY_DEFECT_CANDIDATES,
                                    DEFAULT_DEFECT_CANDIDATES)));
        } catch (RuntimeException e) {
            log.warn("Grounding defect corpus unreachable, no defect candidates this run projectId={}: {}", projectId, e.getMessage());
            return List.of();
        }
        List<GroundingHit> hits = new ArrayList<>();
        for (java.util.Map<String, Object> row : rows == null
                ? List.<java.util.Map<String, Object>>of() : rows) {
            GroundingHit plain = defectHit(row, false);
            if (plain != null) {
                hits.add(plain);
                GroundingHit attribution = defectHit(row, true);
                if (attribution != null) {
                    hits.add(attribution);
                }
            }
        }
        return hits;
    }

    /** Newest-first defect rows of one project; attribution columns stay unread for members. */
    private static final String DEFECT_CORPUS_SQL = """
            SELECT d.id, d.title, d.description, d.severity, d.status,
                   d.closed_reason, d.version, u.display_name AS assignee_name
              FROM tp_defect d
              LEFT JOIN tp_user u ON u.id = d.assignee_id
             WHERE d.project_id = :projectId
             ORDER BY d.updated_at DESC
             LIMIT :depth
            """;

    /**
     * Map one defect row into a grounding candidate. The attribution shape is
     * returned only when the row actually carries a fixer or a closing reason
     * (a plain defect with nobody assigned adds nothing vertical, so members
     * and managers see the same single card); the row's optimistic-lock
     * version rides as the citation revision, naming which state of the record
     * the answer stood on.
     */
    private static GroundingHit defectHit(java.util.Map<String, Object> row, boolean attribution) {
        Object rawId = row.get("id");
        Object rawTitle = row.get("title");
        if (!(rawId instanceof Number id) || !(rawTitle instanceof String title) || title.isBlank()) {
            return null;
        }
        Integer revision = row.get("version") instanceof Number version ? version.intValue() : null;
        StringBuilder text = new StringBuilder()
                .append("严重级别 ").append(DefectLabels.severityLabel(
                        row.get("severity") instanceof Number s ? s.intValue() : 0))
                .append('，').append(DefectLabels.statusLabel(
                        row.get("status") instanceof Number s ? s.intValue() : 0)).append('。');
        if (row.get("description") instanceof String description && !description.isBlank()) {
            text.append(description).append('。');
        }
        if (!attribution) {
            return new GroundingHit(GroundingKernel.KIND_DEFECT, id.longValue(), null,
                    title, text.toString(), 0.0, revision);
        }
        String assignee = row.get("assignee_name") instanceof String name && !name.isBlank()
                ? name : null;
        String closedReason = row.get("closed_reason") instanceof String reason && !reason.isBlank()
                ? reason : null;
        if (assignee == null && closedReason == null) {
            return null;
        }
        if (assignee != null) {
            text.append("修复人：").append(assignee).append('。');
        }
        if (closedReason != null) {
            text.append("关闭原因：").append(closedReason).append('。');
        }
        return new GroundingHit(GroundingKernel.KIND_DEFECT, id.longValue(), null,
                title, text.toString(), 0.0, revision, true);
    }

    /**
     * Batch-load ledger revisions for the candidate doc ids (one IN query, no
     * per-chunk round trip). Fail-soft by design: the revision is an audit
     * anchor, so an unreachable ledger leaves the hits unversioned instead of
     * dropping an otherwise grounded answer.
     */
    private java.util.Map<Long, KnowledgeLedgerFacts> ledgerFacts(List<KnowledgeSearchItem> items) {
        java.util.Map<Long, KnowledgeLedgerFacts> out = new java.util.HashMap<>();
        if (items == null || items.isEmpty()) {
            return out;
        }
        List<Long> ids = items.stream().map(KnowledgeSearchItem::docId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return out;
        }
        try {
            for (java.util.Map<String, Object> row : ledgerJdbc.queryForList(
                    "SELECT id, revision, updated_at FROM tp_knowledge_doc WHERE id IN (:ids)",
                    new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("ids", ids))) {
                Object id = row.get("id");
                if (!(id instanceof Number number)) {
                    continue;
                }
                Integer version = row.get("revision") instanceof Integer v ? v : null;
                out.put(number.longValue(),
                        new KnowledgeLedgerFacts(version, ledgerTimestamp(row.get("updated_at"))));
            }
        } catch (RuntimeException e) {
            log.warn("Grounding ledger read unreachable, candidates carry no revision or update time this run: {}", e.getMessage());
        }
        return out;
    }

    /** JDBC timestamp shapes across drivers -> one OffsetDateTime, absent = null. */
    private static java.time.OffsetDateTime ledgerTimestamp(Object raw) {
        if (raw instanceof java.time.OffsetDateTime value) {
            return value;
        }
        if (raw instanceof java.sql.Timestamp ts) {
            return ts.toInstant().atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime();
        }
        if (raw instanceof java.time.LocalDateTime ldt) {
            return ldt.atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime();
        }
        return null;
    }

    private static GroundingHit toHit(CoreGateway.HelpDocBrief chapter, double baseScore,
                                      String sourceNote) {
        long refId = chapter.id() == null ? 0L : chapter.id();
        return new GroundingHit(GroundingKernel.KIND_HELP, refId, chapter.domainCode(),
                chapter.title(), chapter.bodyMd(), baseScore, null, false, null, null, sourceNote);
    }

    /** Count of question terms appearing in the chapter title. */
    private static int titleOverlap(Set<String> questionTerms, CoreGateway.HelpDocBrief doc) {
        return overlapCount(questionTerms, doc.title());
    }

    /** Count of question terms appearing in the chapter body (rescue channel). */
    private static int bodyOverlap(Set<String> questionTerms, CoreGateway.HelpDocBrief doc) {
        return overlapCount(questionTerms, doc.bodyMd());
    }

    /** Shared term-overlap counter: one counting rule for every lexical channel. */
    private static int overlapCount(Set<String> questionTerms, String text) {
        Set<String> terms = new LinkedHashSet<>(GroundingKernel.termsOf(text));
        return (int) terms.stream().filter(questionTerms::contains).count();
    }

    /**
     * Knowledge-graph material: the saved objects the question names by
     * title, each published as one fact line of what it touches (the core
     * graph kernel is the single reach authority — no second traversal here).
     * An origin with no recorded reach is honest silence, never an empty line.
     * <p>Failure posture matches the other sources: an unreachable core door
     * costs this source, never the turn.
     */
    private List<GroundingHit> graphCandidates(long projectId, String question) {
        List<com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow> rows;
        try {
            rows = coreGateway.graphGroundingRows(projectId, question,
                    intConfig(KEY_GRAPH_ORIGINS, DEFAULT_GRAPH_ORIGINS));
        } catch (RuntimeException e) {
            log.warn("Grounding graph door unreachable, no graph candidates this run projectId={}: {}",
                    projectId, e.getMessage());
            return List.of();
        }
        List<GroundingHit> hits = new ArrayList<>();
        for (com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow row
                : rows == null ? List.<com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow>of() : rows) {
            hits.add(new GroundingHit(GroundingKernel.KIND_GRAPH + "/" + row.originType(),
                    row.originId(), null, row.originLabel(), row.factText(), 0.0));
        }
        return hits;
    }

    private int intConfig(String key, int fallback) {
        String raw = readConfig(key);
        try {
            return raw == null ? fallback : Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private double doubleConfig(String key, double fallback) {
        String raw = readConfig(key);
        try {
            return raw == null ? fallback : Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private String readConfig(String key) {
        try {
            return coreGateway.getSysConfig(key);
        } catch (RuntimeException e) {
            // Config door down → seeded defaults; grounding must never fail a turn over a knob.
            log.warn("Grounding config key read failed key={}: {}", key, e.getMessage());
            return null;
        }
    }
}
