package com.sixbean.testpike.aiservice.llm.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class HfBpeTokenEstimatorGoldenTest {

    private static final String GOLDEN_RESOURCE = "/tokenizer-golden/e11-golden-ids.json";
    private static final String TOKENIZER_RESOURCE = "/tokenizer-golden/qwen3-tokenizer.min.json";

    private static JsonNode golden;

    @BeforeAll
    static void loadGolden() throws Exception {
        ObjectMapper om = new ObjectMapper();
        try (InputStream in = HfBpeTokenEstimatorGoldenTest.class.getResourceAsStream(GOLDEN_RESOURCE)) {
            assertNotNull(in, "golden fixture missing: " + GOLDEN_RESOURCE
                    + " (never rewrite assertions from memory; regenerate the fixture instead)");
            golden = om.readTree(in);
        }
    }

    private static List<Integer> idsOf(String model, String sample) {
        List<Integer> out = new ArrayList<>();
        golden.get(model).get(sample).get("ids").forEach(n -> out.add(n.asInt()));
        return out;
    }

    @Test
    @DisplayName("G1 qwen3 vocab loading: byte-level vocab/merges match the official table (151,643+26 specials/151,387)")
    void loadQwenVocabMetadata() throws Exception {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        assertEquals("hf-bpe-qwen3", est.engineId());
        assertEquals(151_643, est.vocabSize());
        assertEquals(151_387, est.mergeCount());
    }

    @Test
    @DisplayName("G2 production doc bit-exact diff (Chinese text + markdown + arrows, golden 634 tokens)")
    void prodDocBitExact() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        String text = HfBpeTestSupport.sampleText("prod_doc");
        List<Integer> expect = idsOf("qwen3", "prod_doc");
        assertEquals(expect, est.encode(text), "prod_doc token sequence diverges from the golden fixture");
        assertEquals(634, est.countTokens(text));
    }

    @Test
    @DisplayName("G3 pure-Chinese repeat string bit-exact (zh720=720 tokens; cl100k matches the count but sequences must be identical)")
    void zhRepeatBitExact() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        List<Integer> expect = idsOf("qwen3", "zh720");
        assertEquals(expect, est.encode(HfBpeTestSupport.sampleText("zh720")));
    }

    @Test
    @DisplayName("G4 summary-style Chinese bit-exact (golden 300 vs cl100k 444, a 48% overestimate - the founding case for this estimator)")
    void summaryBitExact() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        assertEquals(idsOf("qwen3", "summary"), est.encode(HfBpeTestSupport.sampleText("summary")));
    }

    @Test
    @DisplayName("G5 JSON mix bit-exact (both engines land close on this sample; the sequence must not drift)")
    void jsonMixBitExact() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        assertEquals(idsOf("qwen3", "json_mix"), est.encode(HfBpeTestSupport.sampleText("json_mix")));
    }

    @Test
    @DisplayName("G6 emoji + newline + tab bit-exact (utf-8 four-byte / surrogate-pair boundaries)")
    void emojiBoundaryBitExact() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        assertEquals(idsOf("qwen3", "emoji"), est.encode(HfBpeTestSupport.sampleText("emoji")));
    }

    @Test
    @DisplayName("G7 code snippet bit-exact (Chinese identifiers + comments, mixed CJK/latin symbols)")
    void codeBitExact() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        assertEquals(idsOf("qwen3", "code"), est.encode(HfBpeTestSupport.sampleText("code")));
    }

    @Test
    @DisplayName("G8 markdown table repetition bit-exact (pipe/newline/space combinations)")
    void markdownTableBitExact() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        assertEquals(idsOf("qwen3", "markdown"), est.encode(HfBpeTestSupport.sampleText("markdown")));
    }

    @Test
    @DisplayName("G9 very short text bit-exact (a two-character Chinese affirmation encodes to 1 token)")
    void shortTextBitExact() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        assertEquals(idsOf("qwen3", "short"), est.encode(HfBpeTestSupport.sampleText("short")));
        assertEquals(1, est.countTokens(HfBpeTestSupport.sampleText("short")));
    }

    @Test
    @DisplayName("G10 null/empty safety + leading-space mapping to Ġ (GPT-2 byte table: space -> Ġ)")
    void nullSafeAndSpaceMapping() {
        HfBpeTokenEstimator est = HfBpeTestSupport.qwenFull();
        assertEquals(0, est.countTokens(null));
        assertEquals(0, est.countTokens(""));
        assertTrue(est.encode("你好 世界").size() <= 4, // no-cjk-keep: the Chinese phrase is the tokenizer corpus under test, fidelity is the point
                "word-boundary merge across the space failed (expected at most 4 tokens)");
    }

    @Test
    @DisplayName("G11 engine selection: tokenizer_family=qwen resolves hf-bpe-qwen3; =cl100k resolves the default")
    void registryRoutesByFamily() {
        TokenEstimator qwen = TokenEstimatorRegistry.resolve("qwen", "any-model");
        TokenEstimator fallback = TokenEstimatorRegistry.resolve("cl100k", "any-model");
        assertEquals("hf-bpe-qwen3", qwen.engineId());
        assertEquals("cl100k", fallback.engineId());
    }

    @Test
    @DisplayName("G12 auto inference: provider name containing qwen -> hf-bpe-qwen3; deepseek -> hf-bpe-deepseek-v3; unknown -> calibrated")
    void autoInferenceByProviderName() {
        assertEquals("hf-bpe-qwen3",
                TokenEstimatorRegistry.resolve("auto", "qwen3.8-flash").engineId());
        String ds = TokenEstimatorRegistry.resolve("auto", "deepseek-v4-flash").engineId();
        assertTrue("hf-bpe-deepseek-v3".equals(ds) || ds.startsWith("calibrated"),
                "invalid deepseek auto resolution: " + ds);
        assertTrue(TokenEstimatorRegistry.resolve("auto", "glm-4").engineId().startsWith("calibrated"));
    }

    @Test
    @DisplayName("G13 explicitly configured unknown family fails fast (a wrong engine must never be chosen silently; config errors stay loud)")
    void unknownFamilyFailsFast() {
        assertThrows(IllegalArgumentException.class,
                () -> TokenEstimatorRegistry.resolve("gpt9-family", "m"));
    }

    @Test
    @DisplayName("G14 missing vocab file fails fast at load time (the loader throws when the tokenizer.json resource is absent; silent fallback to cl100k is forbidden)")
    void missingVocabFileFailsFast() {
        assertThrows(IllegalStateException.class,
                () -> HfBpeTokenEstimator.fromResource("/tokenizer-golden/no-such.json", "hf-bpe-x"));
    }
}
