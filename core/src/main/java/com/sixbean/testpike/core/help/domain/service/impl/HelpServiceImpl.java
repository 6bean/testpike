package com.sixbean.testpike.core.help.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.help.api.dto.HelpDocInfo;
import com.sixbean.testpike.core.help.api.dto.HelpIntlChapter;
import com.sixbean.testpike.core.help.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.core.help.api.dto.HelpIntlTranslateResponse;
import com.sixbean.testpike.core.help.domain.component.HelpDocRefusals;
import com.sixbean.testpike.core.help.domain.service.HelpService;
import com.sixbean.testpike.core.help.infrastructure.remote.client.HelpIntlClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;


@Service
public class HelpServiceImpl implements HelpService {

    private static final Logger log = LoggerFactory.getLogger(HelpServiceImpl.class);

    static final String VERSION_KEY = "help.doc-version";
    static final String DEFAULT_LANG = "zh";
    /** Hot-updatable factory-on switch; read fresh per request (K8 read-fresh doctrine). */
    static final String COMPLETION_SWITCH_KEY = "ai.help.intl-completion";
    /** Process ledger family for the completion hop (tail-window replay key). */
    static final String COMPLETION_JOB_KIND = "help-complete";

    private final JdbcTemplate jdbcTemplate;
    private final ConfigCacheHolder configCache;
    private final HelpIntlClient intlClient;
    private final TaskEventWriter trail;
    /** One in-flight completion per (domain, language); entries are released in finally. */
    private final Set<String> completionInFlight = ConcurrentHashMap.newKeySet();

    public HelpServiceImpl(JdbcTemplate jdbcTemplate, ConfigCacheHolder configCache,
                           HelpIntlClient intlClient, TaskEventWriter trail) {
        this.jdbcTemplate = jdbcTemplate;
        this.configCache = configCache;
        this.intlClient = intlClient;
        this.trail = trail;
    }

    @Override
    public List<HelpDocInfo> list(String lang) {
        return jdbcTemplate.query("""
                SELECT id, domain_code, title, CAST(NULL AS TEXT) AS body_md, sort_no, version,
                       to_char(updated_at, 'YYYY-MM-DD HH24:MI:SS') AS updated_at, lang
                FROM tp_help_doc
                WHERE lang = ?
                ORDER BY domain_code, sort_no
                """, (rs, n) -> map(rs, false), normalizeLang(lang));
    }

    @Override
    public List<HelpDocInfo> detail(String domainCode, String lang) {
        String code = domainCode == null ? "" : domainCode.strip();
        if (code.isEmpty()) {
            throw HelpDocRefusals.domainCodeRequired();
        }
        String target = normalizeLang(lang);
        List<HelpDocInfo> stored = readChapters(code, target);
        // Completion triggers only for a non-authoritative language whose domain has
        // a Chinese corpus but incomplete target coverage; the authoritative language
        // and covered languages read straight from storage, and a closed switch never
        // reaches ai-service. Falling back to another language's text is forbidden.
        if (DEFAULT_LANG.equals(target) || !completionEnabled()
                || hasCoverage(code, target) || !hasAnyChapter(code)) {
            return stored;
        }
        return completeAndReRead(code, target, stored);
    }

    private List<HelpDocInfo> readChapters(String code, String lang) {
        return jdbcTemplate.query("""
                SELECT id, domain_code, title, body_md, sort_no, version,
                       to_char(updated_at, 'YYYY-MM-DD HH24:MI:SS') AS updated_at, lang
                FROM tp_help_doc
                WHERE domain_code = ? AND lang = ?
                ORDER BY sort_no
                """, (rs, n) -> map(rs, true), code, lang);
    }

    /**
     * Translate the missing chapters through ai-service, persist them via the
     * idempotent upsert door and serve the completed corpus in the same request.
     * Completion is additive convenience: every failure is recorded as an error
     * frame and swallowed, so opening help never dies because generation is down.
     */
    private List<HelpDocInfo> completeAndReRead(String code, String target, List<HelpDocInfo> stored) {
        String gate = code + ":" + target;
        if (!completionInFlight.add(gate)) {
            return stored;
        }
        String token = trail.newRunToken();
        try {
            Set<Integer> have = stored.stream().map(HelpDocInfo::sortNo).collect(java.util.stream.Collectors.toSet());
            List<HelpIntlChapter> gaps = readChapters(code, DEFAULT_LANG).stream()
                    .filter(chapter -> !have.contains(chapter.sortNo()))
                    .map(chapter -> new HelpIntlChapter(chapter.sortNo(), chapter.title(), chapter.bodyMd()))
                    .toList();
            trail.step(COMPLETION_JOB_KIND, gate, token,
                    "help language completion started: " + gaps.size() + " chapters for " + gate, null);
            if (gaps.isEmpty()) {
                return stored;
            }
            HelpIntlTranslateResponse reply = intlClient.translate(new HelpIntlTranslateRequest(code, target, gaps));
            List<HelpDocInfo> translated = reply.chapters().stream()
                    .map(chapter -> new HelpDocInfo(0L, code, chapter.title(), chapter.bodyMd(),
                            chapter.sortNo(), null, null, target))
                    .toList();
            persistGeneratedChapters(code, target, translated, "ai", null);
            trail.step(COMPLETION_JOB_KIND, gate, token,
                    "help language completion done: " + translated.size() + " chapters stored for " + gate,
                    "model=" + reply.model());
            return readChapters(code, target);
        } catch (RuntimeException failure) {
            log.warn("help language completion hop failed gate={} reason={}", gate, failure.getMessage());
            trail.error(COMPLETION_JOB_KIND, gate, token,
                    "help language completion failed for " + gate, String.valueOf(failure.getMessage()));
            return stored;
        } finally {
            completionInFlight.remove(gate);
        }
    }

    /**
     * Fresh switch read (K8 hot updates must apply mid-session, so the cached
     * holder is deliberately not consulted). Value domain matches the ai-service
     * gate exactly: '1'/'true' on (trimmed, case-folded); absent or anything
     * else off.
     */
    private boolean completionEnabled() {
        List<String> values = jdbcTemplate.query(
                "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                (rs, n) -> rs.getString(1), COMPLETION_SWITCH_KEY);
        String raw = values.isEmpty() ? null : values.get(0);
        if (raw == null) {
            return false;
        }
        String v = raw.trim();
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    @Override
    public boolean hasCoverage(String domainCode, String lang) {
        String code = domainCode == null ? "" : domainCode.strip();
        if (code.isEmpty()) {
            return false;
        }
        Integer gaps = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM (
                    SELECT sort_no FROM tp_help_doc WHERE domain_code = ? AND lang = ?
                    EXCEPT
                    SELECT sort_no FROM tp_help_doc WHERE domain_code = ? AND lang = ?
                ) gap
                """, Integer.class, code, DEFAULT_LANG, code, normalizeLang(lang));
        return gaps == null || gaps == 0;
    }

    @Override
    public boolean hasAnyChapter(String domainCode) {
        String code = domainCode == null ? "" : domainCode.strip();
        if (code.isEmpty()) {
            return false;
        }
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_help_doc WHERE domain_code = ?", Integer.class, code);
        return count != null && count > 0;
    }

    @Override
    public int persistGeneratedChapters(String domainCode, String lang, List<HelpDocInfo> chapters,
                                        String translationSource, String reviewStatus) {
        String code = domainCode == null ? "" : domainCode.strip();
        if (code.isEmpty()) {
            throw new ServiceException("domain_code is required when persisting completed help chapters: "
                    + "set it to the domain code that owns the generated sections (for example llm-configs)",
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (chapters == null || chapters.isEmpty()) {
            return 0;
        }
        String target = normalizeLang(lang);
        String source = translationSource == null || translationSource.isBlank()
                ? "ai" : translationSource.strip().toLowerCase(java.util.Locale.ROOT);
        String review = reviewStatus == null || reviewStatus.isBlank()
                ? null : reviewStatus.strip().toLowerCase(java.util.Locale.ROOT);
        List<String> stamped = jdbcTemplate.query(
                "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                (rs, n) -> rs.getString(1), VERSION_KEY);
        String fallbackVersion = stamped.isEmpty() ? null : stamped.get(0);
        // A translated row is a derivative of its authoritative Chinese pair, so
        // its version must equal that pair's version (per-pair copy). Stamping the
        // global help.doc-version instead desynchronizes the bilingual pair ledger
        // (pair-version-desync). The global value only backstops the zh track
        // itself and translations whose source row is not in the corpus yet.
        java.util.Map<Integer, String> sourceVersions = DEFAULT_LANG.equals(target)
                ? java.util.Map.of()
                : loadSourcePairVersions(code, chapters);
        for (HelpDocInfo chapter : chapters) {
            String effectiveVersion = chapter.version() != null ? chapter.version()
                    : sourceVersions.getOrDefault(chapter.sortNo(), fallbackVersion);
            jdbcTemplate.update("""
                    INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version,
                                            lang, translation_source, review_status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (domain_code, sort_no, lang) DO UPDATE
                       SET title = EXCLUDED.title,
                           body_md = EXCLUDED.body_md,
                           version = EXCLUDED.version,
                           translation_source = EXCLUDED.translation_source,
                           review_status = EXCLUDED.review_status,
                           updated_at = now()
                     WHERE tp_help_doc.title IS DISTINCT FROM EXCLUDED.title
                        OR tp_help_doc.body_md IS DISTINCT FROM EXCLUDED.body_md
                    """, code, chapter.title(), chapter.bodyMd(), chapter.sortNo(),
                    effectiveVersion, target, source, review);
        }
        return chapters.size();
    }

    /** Chinese source-pair versions for the given chapters, keyed by sort number. */
    private java.util.Map<Integer, String> loadSourcePairVersions(String code, List<HelpDocInfo> chapters) {
        List<Integer> sorts = chapters.stream()
                .map(HelpDocInfo::sortNo)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (sorts.isEmpty()) {
            return java.util.Map.of();
        }
        String placeholders = String.join(", ", java.util.Collections.nCopies(sorts.size(), "?"));
        java.util.Map<Integer, String> versions = new java.util.HashMap<>();
        Object[] args = java.util.stream.Stream
                .concat(java.util.stream.Stream.of(code, DEFAULT_LANG), sorts.stream())
                .toArray();
        jdbcTemplate.query(
                "SELECT sort_no, version FROM tp_help_doc WHERE domain_code = ? AND lang = ?"
                        + " AND sort_no IN (" + placeholders + ")",
                (rs, n) -> {
                    versions.put(rs.getInt("sort_no"), rs.getString("version"));
                    return null;
                },
                args);
        return versions;
    }

    @Override
    public String refreshVersion(String version) {
        String value = version == null ? "" : version.strip();
        if (value.isEmpty()) {
            throw HelpDocRefusals.versionRequired();
        }
        int updated = jdbcTemplate.update(
                "UPDATE tp_sys_config SET config_value = ?, updated_at = now() WHERE config_key = ?",
                value, VERSION_KEY);
        if (updated == 0) {
            throw HelpDocRefusals.versionKeyMissing(VERSION_KEY);
        }
        configCache.put(VERSION_KEY, value);
        return value;
    }

    
    /**
     * Resolves the requested chapter language. A blank request keeps the
     * Chinese corpus (first-install default); values are matched case-folded
     * against the stored lowercase language tag. Region and script subtags
     * (en-US, zh-Hans) fold onto their primary tag because the corpus keys
     * rows by primary tag only: without folding, a subtagged write lands on
     * an orphan track no reader ever queries.
     */
    static String normalizeLang(String lang) {
        String value = lang == null ? "" : lang.strip().toLowerCase(java.util.Locale.ROOT);
        if (value.isEmpty()) {
            return DEFAULT_LANG;
        }
        int dash = value.indexOf('-');
        if (dash >= 0) {
            String primary = value.substring(0, dash);
            if (!primary.isEmpty()) {
                value = primary;
            }
        }
        return value;
    }

    private static HelpDocInfo map(java.sql.ResultSet rs, boolean withBody) throws java.sql.SQLException {
        return new HelpDocInfo(rs.getLong("id"), rs.getString("domain_code"), rs.getString("title"),
                withBody ? rs.getString("body_md") : null,
                rs.getInt("sort_no"), rs.getString("version"), rs.getString("updated_at"),
                rs.getString("lang"));
    }
}
