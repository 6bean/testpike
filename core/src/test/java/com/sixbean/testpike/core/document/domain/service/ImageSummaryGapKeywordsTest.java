package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.document.api.dto.ImageSummaryGap;
import com.sixbean.testpike.core.document.domain.component.ImageSummaryGapKeywords;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gap list must be deterministic and explainable: every word the picture
 * carries and the summary misses is listed, a word the summary already wrote
 * never shows up, and an uncomparable picture returns a named reason instead of
 * an empty list pretending "all covered".
 */
class ImageSummaryGapKeywordsTest {

    @Test
    void listsEveryPictureWordTheSummaryNeverWrote() {
        ImageSummaryGap gap = ImageSummaryGapKeywords.compute(
                "登录页 提交按钮", "登录页 用户名 密码框 图形验证码 提交按钮", 2, 40); // no-cjk-keep: fixture text under test is Chinese picture content

        assertEquals(List.of("用户名", "密码框", "图形验证码"), gap.keywords(), // no-cjk-keep: fixture text under test is Chinese picture content
                "the three uncovered cell words are all listed, in first-appearance order");
        assertNull(gap.reason(), "a comparable pair carries no reason code");
    }

    @Test
    void neverReportsWordsTheSummaryAlreadyWrote() {
        ImageSummaryGap gap = ImageSummaryGapKeywords.compute(
                "登录页 用户名 密码框", "登录页 用户名 密码框", 2, 40); // no-cjk-keep: fixture text under test is Chinese picture content

        assertTrue(gap.keywords().isEmpty(), "fully covered text has an empty gap list, got " + gap.keywords());
        for (String covered : List.of("登录页", "用户名", "密码框")) { // no-cjk-keep: fixture text under test is Chinese picture content
            assertFalse(gap.keywords().contains(covered), "a written word must never be flagged: " + covered);
        }
    }

    @Test
    void humanSupplementCountsAsWritten() {
        String summary = "登录页\n\n【人工补充】用户名 密码框"; // no-cjk-keep: fixture text under test is Chinese picture content
        ImageSummaryGap gap = ImageSummaryGapKeywords.compute(
                summary, "登录页 用户名 密码框 图形验证码", 2, 40); // no-cjk-keep: fixture text under test is Chinese picture content

        assertEquals(List.of("图形验证码"), gap.keywords(), // no-cjk-keep: fixture text under test is Chinese picture content
                "words added through the human supplement are written, not missing");
    }

    @Test
    void blankPictureTextNamesTheReasonInsteadOfAFakeList() {
        ImageSummaryGap gap = ImageSummaryGapKeywords.compute("登录页", "  \n ", 2, 40); // no-cjk-keep: fixture text under test is Chinese picture content

        assertTrue(gap.keywords().isEmpty(), "no text means no list");
        assertEquals(ImageSummaryGapKeywords.REASON_NO_OCR_TEXT, gap.reason());
    }

    @Test
    void blankSummaryFlagsEverythingAndNamesTheReason() {
        ImageSummaryGap gap = ImageSummaryGapKeywords.compute(" ", "账号 密码", 2, 40); // no-cjk-keep: fixture text under test is Chinese picture content

        assertEquals(List.of("账号", "密码"), gap.keywords(), // no-cjk-keep: fixture text under test is Chinese picture content
                "a picture without a summary has every word missing");
        assertEquals(ImageSummaryGapKeywords.REASON_NO_SUMMARY, gap.reason());
    }

    @Test
    void listHonoursTheConfiguredCap() {
        ImageSummaryGap gap = ImageSummaryGapKeywords.compute("", "一 二 三 四 五 六 七", 2, 3); // no-cjk-keep: fixture text under test is Chinese picture content
        // single CJK characters are shorter than the minimum length, so widen the floor case below
        assertTrue(gap.keywords().size() <= 3, "the cap bounds the list");

        ImageSummaryGap capped = ImageSummaryGapKeywords.compute("", "账号 密码 验证码 手机号 邮箱", 2, 2); // no-cjk-keep: fixture text under test is Chinese picture content
        assertEquals(2, capped.keywords().size(), "only the first words up to the cap are listed");
    }

    @Test
    void longCjkRunWithoutSeparatorsFallsBackToWindows() {
        ImageSummaryGap gap = ImageSummaryGapKeywords.compute(
                "订单", "订单编号信息查询", 2, 40); // no-cjk-keep: fixture text under test is Chinese picture content

        assertTrue(gap.keywords().stream().allMatch(word -> word.length() == 2),
                "a sentence without separators is cut into minimum-length windows, got " + gap.keywords());
        assertTrue(gap.keywords().size() >= 2, "several windows are listed for a long run");
    }

    @Test
    void latinWordsCompareCaseInsensitively() {
        ImageSummaryGap gap = ImageSummaryGapKeywords.compute(
                "Login button", "LOGIN button Submit", 2, 40);

        assertEquals(List.of("submit"), gap.keywords(),
                "case differences are not gaps; a real gap is listed lowercased");
    }
}
