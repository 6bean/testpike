package com.sixbean.testpike.aiservice.llm.domain.service.impl;

import com.sixbean.testpike.common.util.ActionJsonValidator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolFunction;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.LlmToolCall;
import com.sixbean.testpike.common.util.LlmExtractMarkers;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


class MockLlmProviderTest {

    private final MockLlmProvider provider = new MockLlmProvider("mock-model");
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void providerNameIsMock() {
        assertEquals("mock", provider.providerName());
    }

    @Test
    void outputIsDeterministicAndEchoesLastUserMessage() {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "you are a testing expert"),
                new ChatMessage("user", "登录功能生成用例")), null, null); // no-cjk-keep: requirement corpus echoed verbatim into the mock default-branch content
        LlmChatResult r1 = provider.chat(req);
        LlmChatResult r2 = provider.chat(req);
        assertTrue(r1.content().startsWith("[mock-generated]"));
        assertTrue(r1.content().contains("登录功能生成用例")); // no-cjk-keep: same corpus echo under assertion
        assertEquals(r1.content(), r2.content());
        assertEquals("mock", r1.provider());
        assertEquals("mock-model", r1.model());
        assertEquals(10, r1.promptTokens());
    }

    @Test
    void stage1MarkerReturnsStructuredCaseJson() throws Exception {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "emit " + MockLlmProvider.STAGE1_MARKER),
                new ChatMessage("user", "用户登录功能：输入账号密码点击登录")), null, null); // no-cjk-keep: requirement corpus; the mock derives P0 priority from its CJK login token

        JsonNode root = mapper.readTree(provider.chat(req).content());

        assertTrue(root.has("title"));
        assertTrue(root.has("precondition"));
        assertTrue(root.has("expectedResult"));
        assertTrue(root.path("steps").isArray() && !root.path("steps").isEmpty());
        assertEquals("0", root.path("priority").asText());
        assertEquals(2, root.path("confidence").asInt());
        assertEquals("web", root.path("endType").asText());
    }

    @Test
    void stage2MarkerReturnsActionJsonV2() throws Exception {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "emit " + MockLlmProvider.STAGE2_MARKER),
                new ChatMessage("user", "login feature case")), null, null);

        JsonNode root = mapper.readTree(provider.chat(req).content());

        assertEquals("v2", root.path("version").asText());
        assertTrue(root.path("setup").isArray() && !root.path("setup").isEmpty());
        assertTrue(root.path("steps").isArray() && !root.path("steps").isEmpty());
        assertTrue(root.path("env").has("ENV"));
        assertTrue(root.path("steps").toString().contains("\"css\""));
    }

    /** Drafting marker: deterministic stub-bundle JSON with one rule per requirement line . */
    @Test
    void mockDraftMarker_returnsDeterministicStubBundle() throws Exception {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "emit " + MockLlmProvider.MOCK_DRAFT_GEN_MARKER),
                new ChatMessage("user", "需求描述：POST /api/orders 创建订单\nmock 空间：9")), null, null); // no-cjk-keep: requirement-line prefix the mock parses to locate the endpoint description

        JsonNode root = mapper.readTree(provider.chat(req).content());

        assertTrue(root.path("items").isArray() && !root.path("items").isEmpty());
        JsonNode item = root.path("items").get(0);
        assertEquals("POST", item.path("method").asText(), "leading verb token honored");
        assertTrue(item.path("path").asText().startsWith("/mock/endpoint-"));
        assertTrue(item.path("name").asText().contains("创建订单")); // no-cjk-keep: drafted rule name carries the requirement corpus verbatim
        assertTrue(item.path("responseJson").asText().contains("200"));
    }

    /**
 * Edge-scenarios application point : the drafting marker plus
 * the job-type token in the system prompt must switch the stub branch to the
 * full fault playbook — 400/401/403/429/500 business shapes plus a delay
 * fault and a disconnect fault, all on the drafted endpoint.
 */
    @Test
    void mockDraftEdgeScenariosMarker_returnsFullFaultPlaybook() throws Exception {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "API mock rule drafter ("
                        + MockLlmProvider.MOCK_DRAFT_GEN_MARKER + ", application-point=edge-scenarios)."),
                new ChatMessage("user", "需求描述：GET /api/orders 查询订单\nmock 空间：9")), null, null); // no-cjk-keep: requirement-line prefix the mock parses

        JsonNode items = mapper.readTree(provider.chat(req).content()).path("items");

        assertTrue(items.isArray() && items.size() >= 7, "edge pack must cover the full playbook, got " + items.size());
        java.util.Set<Integer> statuses = new java.util.HashSet<>();
        boolean hasDelay = false;
        boolean hasDisconnect = false;
        for (JsonNode item : items) {
            assertEquals("GET", item.path("method").asText());
            assertTrue(item.path("path").asText().startsWith("/mock/endpoint-"));
            assertTrue(item.path("name").asText().length() > 0);
            JsonNode builder = mapper.readTree(item.path("responseJson").asText());
            JsonNode fault = builder.path("fault");
            if (fault.isObject()) {
                String type = fault.path("type").asText();
                if ("delay".equals(type)) {
                    hasDelay = true;
                } else if ("disconnect".equals(type)) {
                    hasDisconnect = true;
                }
            } else {
                statuses.add(builder.path("status").asInt());
            }
        }
        assertTrue(statuses.containsAll(java.util.Set.of(400, 401, 403, 429, 500)),
                "business-shape items must cover 400/401/403/429/500, got " + statuses);
        assertTrue(hasDelay, "playbook must carry a slow-response delay fault");
        assertTrue(hasDisconnect, "playbook must carry a disconnect fault");
    }

    /**
 * Spec-sync application point : the marker plus the spec-sync
 * job-type token answers contract-sync stub proposals (200 builders carrying
 * a sync body) instead of the nl-stub single-rule shape.
 */
    @Test
    void mockDraftSpecSyncMarker_returnsContractSyncEntries() throws Exception {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "API mock rule drafter ("
                        + MockLlmProvider.MOCK_DRAFT_GEN_MARKER + ", application-point=spec-sync)."),
                new ChatMessage("user", "需求描述：POST /api/orders 创建订单\nmock 空间：9")), null, null); // no-cjk-keep: requirement-line prefix the mock parses

        JsonNode items = mapper.readTree(provider.chat(req).content()).path("items");

        assertTrue(items.isArray() && !items.isEmpty());
        JsonNode item = items.get(0);
        assertEquals("POST", item.path("method").asText());
        JsonNode builder = mapper.readTree(item.path("responseJson").asText());
        assertEquals(200, builder.path("status").asInt(), "sync proposals answer the happy contract shape");
        assertTrue(builder.path("body").has("contractSync"), "sync body must be identifiable");
        assertTrue(item.path("name").asText().contains("contract-sync stub"),
                "spec-sync rule name states its purpose");
    }


    
    private String realStage1Prompt(String requirement) {
        return "请针对以下需求生成 1 条结构化测试用例：\n" + requirement + "\n" // no-cjk-keep: production stage-1 prompt mirror; the mock splits the requirement at this exact marker
                + "输出字段：title（测试目标）、precondition（前置条件）、steps（步骤数组，元素含 " // no-cjk-keep: prompt mirror; the mock cuts the requirement at this literal
                + "description 与 isAssert 0=操作 1=断言，编号从 1 连续）、expectedResult（预期结果）、" // no-cjk-keep: prompt mirror continuation line
                + "priority（0=P0 1=P1 2=P2）、confidence（1=高 2=中 3=低）、endType（web/mobile/pos/multi）。\n" // no-cjk-keep: prompt mirror continuation line
                + "内容语言：zh-CN"; // no-cjk-keep: prompt mirror continuation line
    }

    @Test
    void stage1RealPromptYieldsParsableJsonWithTrueRequirementTitle() throws Exception {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "Senior test engineer, output a structured test case as JSON (marker "
                        + MockLlmProvider.STAGE1_MARKER + "). Write the case content in Simplified Chinese."),
                new ChatMessage("user", realStage1Prompt("用户登录功能：输入用户名和密码，点击登录按钮，验证登录成功后进入首页"))), null, null); // no-cjk-keep: requirement corpus asserted as the derived title

        JsonNode root = mapper.readTree(provider.chat(req).content());

        assertTrue(root.path("title").asText().contains("用户登录功能"), // no-cjk-keep: corpus echo asserted against the derived title
                "title must come from the requirement text, not from the instruction: "
                        + root.path("title").asText());
        assertTrue(root.path("steps").isArray() && !root.path("steps").isEmpty());
        String stepsText = root.path("steps").toString();
        assertTrue(!stepsText.contains("输出字段"), // no-cjk-keep: prompt-mirror literal guarding against instruction bleed into steps
                "steps must not leak the field-instruction scaffold: " + stepsText);
        assertTrue(!stepsText.contains("内容语言"), // no-cjk-keep: prompt-mirror literal guarding against language-directive bleed into steps
                "steps must not leak the language-directive scaffold: " + stepsText);
        assertEquals("0", root.path("priority").asText());
    }

    @Test
    void stage1RealPromptWithAcceptanceCriteriaStaysParsable() throws Exception {
        String prompt = realStage1Prompt("用户注册功能") // no-cjk-keep: requirement corpus asserted as the derived title
                + "\n验收标准（必须逐条覆盖，生成相应步骤）：\n1. 手机号格式校验；2. 注册成功进入首页"; // no-cjk-keep: acceptance-criteria corpus appended behind the extracted requirement
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "emit " + MockLlmProvider.STAGE1_MARKER),
                new ChatMessage("user", prompt)), null, null);
        JsonNode root = mapper.readTree(provider.chat(req).content());
        assertTrue(root.path("title").asText().contains("用户注册功能")); // no-cjk-keep: corpus echo asserted against the derived title
    }

    @Test
    void stage2RealPromptYieldsActionJsonPassingTheValidator() throws Exception {
        String prompt = "请将以下测试用例转换为动作 JSON v2：\n用例标题：用户登录功能\n前置条件：系统登录页可访问\n" // no-cjk-keep: production stage-2 prompt mirror; the mock reads the case title after this exact marker
                + "步骤：\n1. 输入用户名密码（操作）\n2. 点击登录按钮（操作）\n3. 验证进入首页（断言）\n" // no-cjk-keep: case steps corpus mirrored from the production prompt
                + "预期结果：登录成功进入首页\n要求：version=v2、caseId、setup（前置脚本化，登录态用 {{ENV:...}} 占位）、" // no-cjk-keep: requirement corpus mirrored from the production prompt
                + "steps（线性，target 含 css 定位与 chain）、env 必填；动作仅限 goto/click/input/expect/wait/screenshot/if/loop；" // no-cjk-keep: requirement corpus mirrored from the production prompt
                + "单用例步骤 ≤50、嵌套 ≤5。"; // no-cjk-keep: requirement corpus mirrored from the production prompt
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "Test script engineer, output an executable action JSON v2 script (marker "
                        + MockLlmProvider.STAGE2_MARKER + "; element targeting uses the single CSS strategy)."),
                new ChatMessage("user", prompt)), null, null);

        String content = provider.chat(req).content();
        JsonNode root = mapper.readTree(content);
        assertEquals("v2", root.path("version").asText());
        com.sixbean.testpike.common.util.ActionJsonValidator validator =
                new com.sixbean.testpike.common.util.ActionJsonValidator();
        var check = validator.validate(content);
        assertTrue(check.passed(), "generated action JSON must pass the v2 validator: " + check.errors());
    }


    @Test
    void judgeQaMarkerReturnsGroundedQuestionAnswerPairs() throws Exception {
        String chunk = "登录接口需要手机号与验证码，验证码有效期五分钟。"; // no-cjk-keep: document chunk corpus; sourceAnchor must be a verbatim excerpt of it
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "Evaluation-set question generator (" + LlmExtractMarkers.JUDGE_QA_GEN + ")."),
                new ChatMessage("user", "Generate question-answer pairs from this document chunk:\n正文：" + chunk)), null, null); // no-cjk-keep: body prefix the mock parses to locate the chunk

        JsonNode root = mapper.readTree(provider.chat(req).content());
        JsonNode items = root.path("items");
        assertTrue(items.isArray() && items.size() >= 1, "the drafting branch must produce at least one QA pair");
        JsonNode item = items.get(0);
        assertTrue(item.path("question").asText().length() > 0);
        assertTrue(item.path("answer").asText().length() > 0);
        String anchor = item.path("sourceAnchor").asText();
        assertTrue(chunk.contains(anchor), "sourceAnchor must be a verbatim excerpt of the body chunk: " + anchor);
        assertEquals(provider.chat(req).content(), provider.chat(req).content());
    }

    @Test
    void judgeQaMarkerWithoutBodyReturnsEmptyItemsSafely() throws Exception {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model", List.of(
                new ChatMessage("system", "emit " + LlmExtractMarkers.JUDGE_QA_GEN),
                new ChatMessage("user", "Generate question-answer pairs from this document chunk:\n正文：")), null, null); // no-cjk-keep: body prefix with empty content exercises the zero-question path
        JsonNode root = mapper.readTree(provider.chat(req).content());
        assertEquals(0, root.path("items").size(), "a chunk with no body legally yields zero questions; the aggregation fallback lives in the orchestrator");
    }

    @Test
    void fcMarkerWithToolsReturnsDeterministicCallToFirstTool() {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model",
                List.of(new ChatMessage("system", "call tools as needed (marker "
                        + LlmExtractMarkers.FC_TOOL_CALL + ")"),
                        new ChatMessage("user", "search login cases")),
                null, null,
                List.of(new ChatToolDef(new ChatToolFunction("kb_search", "search", null)),
                        new ChatToolDef(new ChatToolFunction("other_tool", "other", null))),
                "auto");
        LlmChatResult r = provider.chat(req);
        assertEquals(1, r.toolCalls().size(), "the FC marker triggers a deterministic call to the first listed tool");
        assertEquals("kb_search", r.toolCalls().get(0).name());
        assertEquals("{}", r.toolCalls().get(0).argumentsJson());
        assertTrue(r.toolCalls().get(0).id().startsWith("mock-call-"));
    }

    @Test
    void fcMarkerWithoutToolsFallsBackToPlainContent() {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model",
                List.of(new ChatMessage("system", "marker " + LlmExtractMarkers.FC_TOOL_CALL),
                        new ChatMessage("user", "anything")),
                null, null);
        LlmChatResult r = provider.chat(req);
        assertEquals(null, r.toolCalls());
        assertTrue(r.content().startsWith("[mock-generated]"));
    }

    @Test
    void fcMarkerWithToolResponsesSkipsFcAndEmitsStage1Case() {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model",
                List.of(new ChatMessage("system", "output a structured test case as JSON (marker "
                                + LlmExtractMarkers.STAGE1_CASE + " with contract slot "
                                + LlmExtractMarkers.FC_TOOL_CALL + ")"),
                        new ChatMessage("user", "login requirement"),
                        ChatMessage.assistantWithToolCalls("",
                                List.of(new LlmToolCall("c1", "kb_search", "{}"))),
                        new ChatMessage("tool", "{\"rows\":1}", "c1", null)),
                null, null,
                List.of(new ChatToolDef(new ChatToolFunction("kb_search", "search", null))),
                "auto");
        LlmChatResult r = provider.chat(req);
        assertEquals(null, r.toolCalls(), "an in-flight tool response means FC is skipped and no new tool_call is issued");
        JsonNode caseJson = null;
        try {
            caseJson = new ObjectMapper().readTree(r.content());
        } catch (Exception ignored) {
        }
        assertTrue(caseJson != null && caseJson.has("title"),
                "the reply falls back to the STAGE1 case JSON: " + r.content());
    }

    @Test
    void missingFcMarkerKeepsLegacyNullToolCalls() {
        ChatCompletionRequest req = new ChatCompletionRequest("mock-model",
                List.of(new ChatMessage("user", "登录功能生成用例")), null, null, // no-cjk-keep: requirement corpus echoed into the default-branch content and asserted below
                List.of(new ChatToolDef(new ChatToolFunction("kb_search", "search", null))), "auto");
        LlmChatResult r = provider.chat(req);
        assertEquals(null, r.toolCalls());
        assertTrue(r.content().contains("登录功能生成用例")); // no-cjk-keep: corpus echo under assertion
    }
}
