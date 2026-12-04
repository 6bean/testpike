package com.sixbean.testpike.core.help.domain.service;

import com.sixbean.testpike.core.help.api.dto.HelpDocInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(classes = com.sixbean.testpike.core.CoreApplication.class)
class HelpCompletionPersistenceTest {

    @Autowired
    private HelpService helpService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM tp_help_doc WHERE domain_code LIKE 'TEST%'");
    }

    private void seed(String domain, int sort, String title, String body, String lang, String source) {
        jdbcTemplate.update(
                "INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, lang, translation_source)"
                        + " VALUES (?, ?, ?, ?, ?, ?)",
                domain, title, body, sort, lang, source);
    }

    private HelpDocInfo chapter(String domain, int sort, String title, String body) {
        return new HelpDocInfo(0L, domain, title, body, sort, null, null, "en");
    }

    @Test
    void persistGeneratedChaptersWritesAiSourcedRowsWithReviewStatus() {
        seed("TESTCOMPL", 1, "第一章", "中文正文一", "zh", "human");
        int written = helpService.persistGeneratedChapters("TESTCOMPL", "en",
                List.of(chapter("TESTCOMPL", 1, "Chapter one", "english body")),
                "ai", "pending_review");
        assertEquals(1, written, "one chapter row lands for the requested language");
        List<HelpDocInfo> en = helpService.detail("TESTCOMPL", "en");
        assertEquals(1, en.size());
        assertEquals("Chapter one", en.get(0).title());
        String source = jdbcTemplate.queryForObject(
                "SELECT translation_source FROM tp_help_doc WHERE domain_code = 'TESTCOMPL' AND lang = 'en'",
                String.class);
        assertEquals("ai", source, "AI completion rows must carry an auditable origin tag");
        String review = jdbcTemplate.queryForObject(
                "SELECT review_status FROM tp_help_doc WHERE domain_code = 'TESTCOMPL' AND lang = 'en'",
                String.class);
        assertEquals("pending_review", review, "generated rows enter the management-side review ledger");
    }

    @Test
    void translatedRowInheritsItsSourcePairVersionNotTheGlobalDocVersion() {
        jdbcTemplate.update(
                "INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, lang,"
                        + " translation_source, version) VALUES (?, ?, ?, ?, 'zh', 'human', ?)",
                "TESTCOMPL", "zh title pair", "zh body pair", 1, "2.93");
        helpService.persistGeneratedChapters("TESTCOMPL", "en",
                List.of(chapter("TESTCOMPL", 1, "Chapter one", "english body")), "ai", null);
        String version = jdbcTemplate.queryForObject(
                "SELECT version FROM tp_help_doc WHERE domain_code = 'TESTCOMPL'"
                        + " AND lang = 'en' AND sort_no = 1",
                String.class);
        assertEquals("2.93", version,
                "a derived row copies the version of the Chinese pair it translates");
    }

    @Test
    void zhTrackAndOrphanTranslationsKeepTheGlobalVersionFallback() {
        String global = jdbcTemplate.queryForObject(
                "SELECT config_value FROM tp_sys_config WHERE config_key = 'help.doc-version'",
                String.class);
        helpService.persistGeneratedChapters("TESTCOMPL", "en",
                List.of(chapter("TESTCOMPL", 9, "Orphan chapter", "no zh source row")), "ai", null);
        String orphan = jdbcTemplate.queryForObject(
                "SELECT version FROM tp_help_doc WHERE domain_code = 'TESTCOMPL'"
                        + " AND lang = 'en' AND sort_no = 9",
                String.class);
        assertEquals(global, orphan,
                "without a source pair the global doc-version still backstops the row");
        helpService.persistGeneratedChapters("TESTCOMPL", "zh",
                List.of(new HelpDocInfo(0L, "TESTCOMPL", "new zh chapter", "zh body", 8, null, null, "zh")),
                "human", null);
        String zh = jdbcTemplate.queryForObject(
                "SELECT version FROM tp_help_doc WHERE domain_code = 'TESTCOMPL'"
                        + " AND lang = 'zh' AND sort_no = 8",
                String.class);
        assertEquals(global, zh,
                "the authoritative track keeps falling back to the global version");
    }

    @Test
    void persistGeneratedChaptersReplayIsIdempotentAndFreezesTimestamps() {
        helpService.persistGeneratedChapters("TESTCOMPL", "en",
                List.of(chapter("TESTCOMPL", 1, "Chapter one", "english body")), "ai", null);
        String firstStamp = jdbcTemplate.queryForObject(
                "SELECT to_char(updated_at, 'YYYY-MM-DD HH24:MI:SS.US') FROM tp_help_doc"
                        + " WHERE domain_code = 'TESTCOMPL' AND lang = 'en' AND sort_no = 1",
                String.class);
        int second = helpService.persistGeneratedChapters("TESTCOMPL", "en",
                List.of(chapter("TESTCOMPL", 1, "Chapter one", "english body")), "ai", null);
        String secondStamp = jdbcTemplate.queryForObject(
                "SELECT to_char(updated_at, 'YYYY-MM-DD HH24:MI:SS.US') FROM tp_help_doc"
                        + " WHERE domain_code = 'TESTCOMPL' AND lang = 'en' AND sort_no = 1",
                String.class);
        assertEquals(1, second, "the logical row still exists after the replay");
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_help_doc WHERE domain_code = 'TESTCOMPL' AND lang = 'en'",
                Integer.class), "replay must not duplicate rows");
        assertEquals(firstStamp, secondStamp,
                "identical replay must not rewrite updated_at (R28 empty-save idempotency)");
    }

    @Test
    void persistGeneratedChaptersRewritesOnlyChangedContentRows() {
        helpService.persistGeneratedChapters("TESTCOMPL", "en",
                List.of(chapter("TESTCOMPL", 1, "Chapter one", "old body")), "ai", null);
        helpService.persistGeneratedChapters("TESTCOMPL", "en",
                List.of(chapter("TESTCOMPL", 1, "Chapter one", "new body")), "ai", null);
        assertEquals("new body", helpService.detail("TESTCOMPL", "en").get(0).bodyMd(),
                "a content-bearing replay updates the row in place");
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_help_doc WHERE domain_code = 'TESTCOMPL' AND lang = 'en'",
                Integer.class));
    }

    @Test
    void persistNeverTouchesTheChineseCorpusRows() {
        seed("TESTCOMPL", 1, "第一章", "中文正文一", "zh", "human");
        helpService.persistGeneratedChapters("TESTCOMPL", "en",
                List.of(chapter("TESTCOMPL", 1, "Chapter one", "english body")), "ai", null);
        List<HelpDocInfo> zh = helpService.detail("TESTCOMPL", "zh");
        assertEquals(1, zh.size());
        assertEquals("第一章", zh.get(0).title());
        assertEquals("中文正文一", zh.get(0).bodyMd(), "zh rows keep their authored semantics untouched");
        assertEquals("human", jdbcTemplate.queryForObject(
                "SELECT translation_source FROM tp_help_doc WHERE domain_code = 'TESTCOMPL' AND lang = 'zh'",
                String.class));
    }

    @Test
    void hasCoverageFalseWhileTargetLanguageIsMissingOrPartial() {
        seed("TESTCOMPL", 1, "第一章", "a", "zh", "human");
        seed("TESTCOMPL", 2, "第二章", "b", "zh", "human");
        assertFalse(helpService.hasCoverage("TESTCOMPL", "en"),
                "no english chapter yet: completion is required");
        seed("TESTCOMPL", 1, "Chapter one", "a-en", "en", "ai");
        assertFalse(helpService.hasCoverage("TESTCOMPL", "en"),
                "partial coverage (sort_no 2 missing) still counts as a gap");
        seed("TESTCOMPL", 2, "Chapter two", "b-en", "en", "ai");
        assertTrue(helpService.hasCoverage("TESTCOMPL", "en"),
                "every zh sort_no has an english row: zero re-translation on the next read");
    }

    @Test
    void hasAnyChapterDetectsTheBothLanguagesMissingShape() {
        assertFalse(helpService.hasAnyChapter("TESTCOMPL"),
                "unknown domain has neither zh nor en content: whole-chapter generation applies");
        seed("TESTCOMPL", 1, "Chapter only in english", "body", "en", "ai");
        assertTrue(helpService.hasAnyChapter("TESTCOMPL"),
                "a domain holding only translated rows is not a both-missing domain");
    }

    @Test
    void coverageJudgementIsLanguageNormalisedLikeTheReadChannel() {
        seed("TESTCOMPL", 1, "第一章", "a", "zh", "human");
        seed("TESTCOMPL", 1, "Chapter one", "a-en", "en", "ai");
        assertTrue(helpService.hasCoverage("TESTCOMPL", " en "),
                "lang argument keeps the trim + case-fold contract of detail()");
        assertTrue(helpService.hasCoverage("TESTCOMPL", "EN"),
                "case-folded request tags hit the stored lowercase corpus");
        assertTrue(helpService.hasCoverage("TESTCOMPL", null),
                "a blank lang resolves to the zh corpus, which is covered by the zh seed");
    }
}
