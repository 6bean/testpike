package com.sixbean.testpike.common.genkit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract tests for the deterministic gap filler that closes the non-UI
 * action family's mechanical gaps (conn / match / target / placeholder
 * lexicon) before any LLM re-issue is attempted. Each branch is asserted
 * both ways: the fix lands where it should, and nothing else is touched.
 */
class ScriptMechanicalGapFillerTest {

    private final ScriptMechanicalGapFiller filler = new ScriptMechanicalGapFiller();
    private final ObjectMapper mapper = new ObjectMapper();

    private String script(String steps) {
        return "{\"version\":\"v2\",\"caseId\":\"c1\",\"env\":{\"name\":\"sit\"},\"steps\":"
                + steps + "}";
    }

    private JsonNode steps(String filledScript) throws Exception {
        return mapper.readTree(filledScript).path("steps");
    }

    /** One project-scoped connection: the filler stamps its name into conn. */
    @Test
    void sqlStepWithoutConn_getsTheOnlyCandidateName() throws Exception {
        String draft = script("[{\"action\":\"sql.assert\",\"description\":\"落库校验\","
                + "\"sql\":\"SELECT brand_code FROM t_brand LIMIT 1\","
                + "\"expect\":{\"rowValueEquals\":\"BR001\"}}]");
        var result = filler.fill(draft, List.of("DB_SIT"));
        JsonNode step = steps(result.script()).get(0);
        assertEquals("DB_SIT", step.path("conn").asText());
        assertTrue(result.notes().isEmpty(), "single candidate needs no human note: "
                + result.notes());
    }

    /** Several connections: never guess — annotate and list the candidates. */
    @Test
    void sqlStepWithoutConn_multipleCandidates_annotatesWithoutGuessing() throws Exception {
        String draft = script("[{\"action\":\"sql.query\",\"description\":\"查品牌\","
                + "\"sql\":\"SELECT 1\",\"expect\":{\"rowCountAtLeast\":1}}]");
        var result = filler.fill(draft, List.of("DB_SIT", "DB_UAT"));
        assertFalse(steps(result.script()).get(0).has("conn"), "must not pick one arbitrarily");
        assertEquals(1, result.notes().size());
        String note = result.notes().get(0);
        assertTrue(note.contains("DB_SIT") && note.contains("DB_UAT"), "candidates listed: " + note);
        assertTrue(note.contains("需人工精化"), "human-refinement wording: " + note);
    }

    /** No usable connection: honestly drop the step, keep the rest byte-equal. */
    @Test
    void sqlStepWithoutConn_noCandidate_dropsStepAndKeepsOthersIntact() throws Exception {
        String other = "{\"action\":\"goto\",\"target\":{\"css\":\"body\",\"chain\":[\"css\"]},"
                + "\"url\":\"{{ENV:BASE_URL}}/login\",\"description\":\"打开登录页\"}";
        String draft = script("[" + "{\"action\":\"sql.assert\",\"conn\":\"\","
                + "\"sql\":\"SELECT 1\",\"expect\":{\"rowCountAtLeast\":1},\"description\":\"落库校验\"},"
                + other + "]");
        var result = filler.fill(draft, List.of());
        JsonNode steps = steps(result.script());
        assertEquals(1, steps.size(), "sql step dropped");
        assertEquals("goto", steps.get(0).path("action").asText());
        assertEquals(1, result.notes().size());
        assertTrue(result.notes().get(0).contains("本步数据库校验已跳过"), result.notes().get(0));
    }

    /** console.assert carries no locator: dropping the stray target changes nothing else. */
    @Test
    void consoleAssert_strayTargetRemoved_siblingsUnchanged() throws Exception {
        String draft = script("[{\"action\":\"console.assert\",\"mode\":\"fail\","
                + "\"level\":[\"error\"],\"target\":{\"css\":\".x\",\"chain\":[\"css\"]},"
                + "\"description\":\"无报错\"},"
                + "{\"action\":\"expect\",\"target\":{\"css\":\"#ok\",\"chain\":[\"css\"]},"
                + "\"expect\":{\"text\":\"成功\"},\"description\":\"看到成功\"}]");
        var result = filler.fill(draft, List.of("DB_SIT"));
        JsonNode first = steps(result.script()).get(0);
        assertFalse(first.has("target"), "stray locator removed");
        assertEquals("fail", first.path("mode").asText(), "every other key kept");
        assertTrue(steps(result.script()).get(1).path("target").has("css"),
                "expect step keeps its locator");
    }

    /** net.assert without match but with a url: derive the urlPattern mechanically. */
    @Test
    void netAssert_urlPresent_derivesMatchPattern() throws Exception {
        String draft = script("[{\"action\":\"net.assert\",\"window\":\"current\","
                + "\"url\":\"https://shop.example.com/api/v1/orders\","
                + "\"expect\":{\"status\":200},\"description\":\"订单接口返回 200\"}]");
        var result = filler.fill(draft, List.of());
        JsonNode step = steps(result.script()).get(0);
        String pattern = step.path("match").path("urlPattern").asText();
        assertTrue(pattern.contains("api/v1/orders"), "pattern derived from url path: " + pattern);
    }

    /** net.assert with no anchor at all: honest drop, annotated. */
    @Test
    void netAssert_urlAbsent_stepDroppedWithNote() throws Exception {
        String draft = script("[{\"action\":\"net.assert\",\"expect\":{\"status\":200},"
                + "\"description\":\"接口返回 200\"}]");
        var result = filler.fill(draft, List.of());
        assertEquals(0, steps(result.script()).size());
        assertEquals(1, result.notes().size());
        assertTrue(result.notes().get(0).contains("本步网络断言已跳过"), result.notes().get(0));
    }

    /** Dotted DATA placeholder normalises to the underscore identifier form. */
    @Test
    void dottedDataPlaceholder_normalisedToLegalLexicon() throws Exception {
        String draft = script("[{\"action\":\"input\",\"target\":{\"css\":\"#brand\","
                + "\"chain\":[\"css\"]},\"value\":\"{{DATA:brand.code}}\","
                + "\"description\":\"录入品牌编码\"}]");
        var result = filler.fill(draft, List.of());
        JsonNode step = steps(result.script()).get(0);
        assertEquals("{{DATA:brand_code}}", step.path("value").asText());
    }

    /** Legal lexicons are never touched — no false positives on normal scripts. */
    @Test
    void legalPlaceholders_andUnrepairableShapes_leftAsIs() throws Exception {
        String draft = script("[{\"action\":\"goto\",\"url\":\"{{ENV:BASE_URL}}/login\","
                + "\"target\":{\"css\":\"body\",\"chain\":[\"css\"]},"
                + "\"description\":\"示例 {{DATA:a.b}} 字样不改动说明文本\"},"
                + "{\"action\":\"input\",\"target\":{\"css\":\"#x\",\"chain\":[\"css\"]},"
                + "\"value\":\"{{DATA:.bad}}\",\"description\":\"坏形保留由校验器判\"}]");
        var result = filler.fill(draft, List.of());
        JsonNode steps = steps(result.script());
        assertEquals("{{ENV:BASE_URL}}/login", steps.get(0).path("url").asText());
        assertTrue(steps.get(0).path("description").asText().contains("{{DATA:a.b}}"),
                "description text never rewritten");
        assertEquals("{{DATA:.bad}}", steps.get(1).path("value").asText(),
                "unrepairable shape kept for the validator to reject");
    }

    /** A draft that does not even parse is handed back untouched (validator keeps its own verdict). */
    @Test
    void unparsableDraft_returnedUnchanged() {
        String draft = "not a json {{{";
        var result = filler.fill(draft, List.of("DB_SIT"));
        assertEquals(draft, result.script());
        assertEquals(List.of(), result.notes());
    }

    /** Synonym match types fold onto the canonical vocabulary; meaning unchanged. */
    @Test
    void expectSynonymMatchType_foldedToCanonical() throws Exception {
        String draft = script("[{\"action\":\"expect\",\"target\":{\"text\":\"登录成功\"},"
                + "\"matchType\":\"equals\",\"description\":\"断言登录成功\"}]");
        var result = filler.fill(draft, List.of());
        JsonNode step = steps(result.script()).get(0);
        assertEquals("exact", step.path("matchType").asText());
        assertEquals(1, result.notes().size());
        assertTrue(result.notes().get(0).contains("equals"), result.notes().get(0));
    }

    /** "must not be present" becomes the contract's state=detached assertion. */
    @Test
    void expectAbsenceMatchType_rewrittenToDetachedState() throws Exception {
        String draft = script("[{\"action\":\"expect\",\"target\":{\"text\":\"登录失败\"},"
                + "\"matchType\":\"absent\",\"description\":\"断言不再出现失败提示\"}]");
        var result = filler.fill(draft, List.of());
        JsonNode step = steps(result.script()).get(0);
        assertFalse(step.has("matchType"), "non-contract type dropped");
        assertEquals("detached", step.path("state").asText());
        assertEquals("登录失败", step.path("target").path("text").asText(), "assertion anchor kept");
        assertEquals(1, result.notes().size());
    }

    /** Without any anchor the absence rewrite is impossible: validator keeps its verdict. */
    @Test
    void expectAbsenceWithoutAnchor_leftForValidator() throws Exception {
        String draft = script("[{\"action\":\"expect\",\"matchType\":\"absent\","
                + "\"description\":\"断言不存在\"}]");
        var result = filler.fill(draft, List.of());
        JsonNode step = steps(result.script()).get(0);
        assertEquals("absent", step.path("matchType").asText());
        assertFalse(step.has("state"));
        assertTrue(result.notes().isEmpty());
    }

    /** Illustration echoes name nothing: dropped from payload and description alike. */
    @Test
    void illustrationPlaceholder_strippedFromPayloadAndDescription() throws Exception {
        String draft = script("[{\"action\":\"input\",\"target\":{\"css\":\"#u\",\"chain\":[\"css\"]},"
                + "\"value\":\"{{DATA:...}}\",\"description\":\"按 {{DATA:键名}} 填入\"}]");
        var result = filler.fill(draft, List.of());
        JsonNode step = steps(result.script()).get(0);
        assertEquals("", step.path("value").asText());
        assertEquals("按  填入", step.path("description").asText());
    }

    /** Nested expect rows inside if/loop containers get the same normalization. */
    @Test
    void nestedExpectInsideCondition_normalized() throws Exception {
        String draft = script("[{\"action\":\"if\",\"condition\":\"{{VAR:1.flag}}\",\"steps\":["
                + "{\"action\":\"expect\",\"target\":{\"css\":\"#tip\",\"chain\":[\"css\"]},"
                + "\"matchType\":\"equals\",\"description\":\"断言提示文案\"}]}]");
        var result = filler.fill(draft, List.of());
        JsonNode nested = steps(result.script()).get(0).path("steps").get(0);
        assertEquals("exact", nested.path("matchType").asText());
    }

    /**
     * Save-door pass folds ONLY the match-type vocabulary: unlike the full fill
     * it drops no sql step, stamps no conn and rewrites no placeholder, so the
     * core validator keeps every other verdict byte-for-byte.
     */
    @Test
    void saveDoorPass_foldsSynonymsOnly_otherMechanicalRewritesUntouched() throws Exception {
        String draft = script("[{\"action\":\"sql.assert\",\"conn\":\"\",\"sql\":\"SELECT 1\","
                + "\"expect\":{\"rowCountAtLeast\":1},\"description\":\"{{DATA:brand.code}}\"},"
                + "{\"action\":\"expect\",\"target\":{\"text\":\"登录成功\"},"  // no-cjk-keep: zh on-screen wording pinned by tests/product ledger
                + "\"matchType\":\"equals\",\"description\":\"断言登录成功\"},"  // no-cjk-keep: zh on-screen wording pinned by tests/product ledger
                + "{\"action\":\"expect\",\"target\":{\"text\":\"x\"},"
                + "\"matchType\":\"fuzzy\",\"description\":\"保留由校验器判\"}]");  // no-cjk-keep: zh on-screen wording pinned by tests/product ledger
        var result = filler.canonicalizeMatchTypes(draft);
        JsonNode steps = steps(result.script());
        assertEquals(3, steps.size(), "no step is dropped on the canonical pass");
        assertEquals("", steps.get(0).path("conn").asText(), "conn left for the full fill pass");
        assertEquals("{{DATA:brand.code}}", steps.get(0).path("description").asText(),
                "placeholders untouched on this pass");
        assertEquals("exact", steps.get(1).path("matchType").asText());
        assertEquals("fuzzy", steps.get(2).path("matchType").asText(),
                "no equivalent: the validator keeps its own verdict");
        assertEquals(1, result.notes().size(), String.valueOf(result.notes()));
        assertTrue(result.notes().get(0).contains("equals"), result.notes().get(0));
    }

    /** The canonical walk mirrors the save-door validator: setup rows and elseSteps containers. */
    @Test
    void saveDoorPass_setupArrayAndElseSteps_folded() throws Exception {
        String draft = "{\"version\":\"v2\",\"setup\":[{\"action\":\"expect\","
                + "\"target\":{\"text\":\"就绪\"},\"matchType\":\"include\"}],"  // no-cjk-keep: zh on-screen wording pinned by tests/product ledger
                + "\"steps\":[{\"action\":\"if\",\"condition\":\"{{VAR:1.flag}}\",\"elseSteps\":["
                + "{\"action\":\"expect\",\"target\":{\"css\":\"#e\"},\"matchType\":\"equals\"}]}]}";
        var result = filler.canonicalizeMatchTypes(draft);
        JsonNode root = mapper.readTree(result.script());
        assertEquals("contains", root.path("setup").get(0).path("matchType").asText());
        assertEquals("exact",
                root.path("steps").get(0).path("elseSteps").get(0).path("matchType").asText());
        assertEquals(2, result.notes().size(), String.valueOf(result.notes()));
    }

    /** Absence family keeps its contract-equivalent rewrite on the canonical pass too. */
    @Test
    void saveDoorPass_absenceFamily_foldedToDetached() throws Exception {
        String draft = script("[{\"action\":\"expect\",\"target\":{\"text\":\"失败提示\"},"  // no-cjk-keep: zh on-screen wording pinned by tests/product ledger
                + "\"matchType\":\"absent\",\"description\":\"断言不再出现失败提示\"}]");  // no-cjk-keep: zh on-screen wording pinned by tests/product ledger
        var result = filler.canonicalizeMatchTypes(draft);
        JsonNode step = steps(result.script()).get(0);
        assertFalse(step.has("matchType"), "non-contract type replaced by the detached state");
        assertEquals("detached", step.path("state").asText());
        assertEquals(1, result.notes().size());
    }

    /** An unparsable draft is handed back untouched: the validator keeps its verdict. */
    @Test
    void saveDoorPass_unparsableDraft_returnedUnchanged() {
        String draft = "not a json {{{";
        var result = filler.canonicalizeMatchTypes(draft);
        assertEquals(draft, result.script());
        assertEquals(List.of(), result.notes());
    }
}
