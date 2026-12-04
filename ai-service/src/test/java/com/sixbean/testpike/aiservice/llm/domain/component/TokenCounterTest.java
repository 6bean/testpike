package com.sixbean.testpike.aiservice.llm.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


class TokenCounterTest {

    private final TokenCounter counter = new TokenCounter();

    @Test
    void countTokens_baselineTextNonZeroAndStable() {
        assertEquals(1, counter.countTokens("字")); // no-cjk-keep: single CJK char tokenization baseline is the behavior under test
        assertEquals(counter.countTokens("hello world"), counter.countTokens("hello world"));
        assertTrue(counter.countTokens("hello world") >= 2);
    }

    @Test
    void countTokens_pureChineseParagraphWithinMeasuredDeviationBand() {
        String zh = "系统应支持用户使用手机号登录，并接受短信验证码。".repeat(30); // no-cjk-keep: Chinese corpus whose measured token-ratio band is asserted
        int tokens = counter.countTokens(zh);
        assertTrue(tokens >= zh.length() * 0.65 && tokens <= zh.length() * 0.85,
                "Chinese token count outside measured band: " + tokens + "/" + zh.length());
    }

    @Test
    void constantEstimateOverestimatesMixedScript_directionPinned() {
        String mixed = "需求点提取功能（F2）：分块后调用 LLM 抽取 title 与验收标准。".repeat(8); // no-cjk-keep: CJK/Latin mixed corpus pinning the overestimate direction
        long constEstimate = Math.round(mixed.length() * 512.0 / 480);
        assertTrue(constEstimate >= counter.countTokens(mixed),
                "constant estimate must overestimate (conservative); a reversal means tokenizer assumptions changed and require recalibration");
    }

    @Test
    void countMessages_equalsSumOfPartCounts() {
        List<String> parts = List.of("You are an assistant", "Summarize the document chunks below");
        long sum = parts.stream().mapToLong(counter::countTokens).sum();
        assertEquals(sum, counter.countTexts(parts));
    }

    @Test
    void emptyInputReturnsZero() {
        assertEquals(0, counter.countTokens(null));
        assertEquals(0, counter.countTokens(""));
        assertEquals(0, counter.countTexts(List.of()));
    }
}
