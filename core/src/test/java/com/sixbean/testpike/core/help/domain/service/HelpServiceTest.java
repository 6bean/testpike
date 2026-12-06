package com.sixbean.testpike.core.help.domain.service;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.help.api.dto.HelpDocInfo;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(classes = com.sixbean.testpike.core.CoreApplication.class)
class HelpServiceTest {

    @Autowired
    private HelpService helpService;

    @Autowired
    private ConfigService configService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM tp_help_doc WHERE domain_code LIKE 'TEST%'");
    }

    private void seed(String domain, int sort, String title, String body) {
        jdbcTemplate.update(
                "INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no) VALUES (?, ?, ?, ?)",
                domain, title, body, sort);
    }

    private void seed(String domain, int sort, String title, String body, String lang) {
        jdbcTemplate.update(
                "INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, lang) VALUES (?, ?, ?, ?, ?)",
                domain, title, body, sort, lang);
    }

    @Test
    void langChannelKeepsEachLocaleSeparate() {
        seed("TEST", 1, "English chapter", "english body", "en");
        seed("TEST", 1, "Chinese chapter", "chinese body", "zh");
        List<HelpDocInfo> en = helpService.detail("TEST", "en");
        List<HelpDocInfo> zh = helpService.detail("TEST", " ZH ");
        assertEquals(1, en.size(), "en channel sees only the english chapter");
        assertEquals("English chapter", en.get(0).title());
        assertEquals("en", en.get(0).lang(), "lang travels with every row");
        assertEquals(1, zh.size(), "lang is matched case-folded and trimmed");
        assertEquals("Chinese chapter", zh.get(0).title());
        assertEquals(1, helpService.list("en").stream()
                .filter(d -> d.domainCode().equals("TEST")).count(),
                "list channel filters by lang too");
    }

    @Test
    void blankLangKeepsChineseCorpusDefault() {
        seed("TEST", 1, "legacy row without lang", "body");
        assertEquals("zh", helpService.detail("TEST", null).get(0).lang(),
                "callers that predate the lang parameter still read the zh corpus");
        assertEquals("zh", helpService.detail("TEST", "   ").get(0).lang());
    }

    @Test
    void duplicateDomainSortAcrossLangAllowedSameLangRejected() {
        seed("TEST", 7, "first zh row", "a", "zh");
        seed("TEST", 7, "same sort in en", "b", "en");
        org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.dao.DuplicateKeyException.class,
                () -> seed("TEST", 7, "dup zh row", "c", "zh"),
                "unique key (domain_code, sort_no, lang) still rejects an exact triple");
    }

    @Test
    void chapterList_sortedBySortAscWithinDomain_withoutBody() {
        seed("TEST", 2, "第二章", "正文二");
        seed("TEST", 1, "第一章", "正文一");
        seed("TEST", 3, "第三章", "正文三");
        seed("TEST2", 1, "另一域", "正文X");
        List<HelpDocInfo> mine = helpService.list(null).stream()
                .filter(d -> d.domainCode().startsWith("TEST")).toList();
        assertEquals(4, mine.size(), "TEST/TEST2 种子行全在列");
        assertEquals("TEST", mine.get(0).domainCode(), "列表按域码升序归组");
        assertEquals(List.of(1, 2, 3, 4).subList(0, 3),
                List.of(mine.get(0).sortNo(), mine.get(1).sortNo(), mine.get(2).sortNo()),
                "域内 sort_no 升序");
        assertEquals("第一章", mine.get(0).title());
        assertNull(mine.get(0).bodyMd(), "列表态不传输正文（抽屉索引只需标题）");
        assertNotNull(mine.get(0).version(), "版本随行携带（红线 8 同步条款消费面）");
    }

    @Test
    void domainDetail_includesBody_missingDomainReturnsEmptyList() {
        seed("TEST", 2, "第二章", "正文二\n含换行");
        seed("TEST", 1, "第一章", "正文一");
        List<HelpDocInfo> docs = helpService.detail("TEST", null);
        assertEquals(2, docs.size());
        assertEquals(1, docs.get(0).sortNo(), "详情同序=sort_no 升序");
        assertEquals("正文二\n含换行", docs.get(1).bodyMd());
        assertTrue(helpService.detail("NO_SUCH_DOMAIN", null).isEmpty(), "missing domain = empty list, not an error");
        ServiceException emptyCode = assertThrows(ServiceException.class,
                () -> helpService.detail("  ", null));
        // provenance: HelpDocRefusals empty-domain refusal (names the literal top-bar entry)
        assertTrue(emptyCode.getMessage().contains("top bar"),
                "refusal must give the literal entry path: " + emptyCode.getMessage());
        assertTrue(emptyCode.getMessage().contains("help entry"),
                "refusal must name the entry widget: " + emptyCode.getMessage());
    }

    @Test
    void versionHotUpdate_takesEffectImmediately_blankVersionRejected() {
        String original = configService.getValue("help.doc-version", null);
        assertNotNull(original, "V88 种子键 help.doc-version 必须在位（坑1 落库实证）");
        try {
            String updated = helpService.refreshVersion("2.41-test");
            assertEquals("2.41-test", updated);
            assertEquals("2.41-test", configService.getValue("help.doc-version", null),
                    "K8 写路径同步缓存=读侧零重启见新值（TC-K8-02 基径）");
            ServiceException blank = assertThrows(ServiceException.class,
                    () -> helpService.refreshVersion("   "));
            // provenance: HelpDocRefusals empty-version refusal (correct-format example inline)
            assertTrue(blank.getMessage().contains("for example"),
                    "required-field refusal must show a correct-format example: " + blank.getMessage());
            assertThrows(ServiceException.class, () -> helpService.refreshVersion(null));
            assertEquals("2.41-test", configService.getValue("help.doc-version", null),
                    "400 拒绝不得半写");
        } finally {
            helpService.refreshVersion(original);
        }
        assertEquals(original, configService.getValue("help.doc-version", null), "恢复原值");
    }
}
