package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.domain.component.StepVariableKeySets;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmChatHandle;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackNotice;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.common.mq.AiGenMessage;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Revision-round credential guide: when the posture gate rejects a plaintext
 * credential, the repair advice alone ("switch to {{ENV:key}} / {{DATA:key}}")
 * left the model without the project's real key names, so every revision round
 * reproduced the same rejection (self-heal impossible by construction). The
 * targeted revision feedback must therefore carry the real variable-key surface
 * read through the existing gate component; non-credential rejections keep the
 * feedback unchanged and an unreadable key source never produces a fake guide.
 * <p>
 * L2 stance: mocked infrastructure (LLM chain / core gateway / key-set JDBC
 * door); the whole generation ring, style contract and variable gate are real.
 */
class CredentialRevisionKeyGuideTest {

    private static final long TASK_ID = 1017L;
    private static final long PROJECT_ID = 3L;
    private static final long OPERATOR_ID = 11L;
    private static final long NEW_CASE_ID = 10171L;

    private static final String ENV_SQL_MARK = "tp_project_env";
    private static final String DATA_SQL_MARK = "tp_data_pool_item";

    private final CoreGateway coreGateway = GenWiringHarness.mockCoreGateway();
    private final LlmFallbackChain llmChain = GenWiringHarness.mockLlmChain();
    private final ProjectLlmRouter llmRouter = GenWiringHarness.mockLlmRouter();
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final StepVariableKeySets keySets = new StepVariableKeySets(jdbc);

    private final List<String> stage2Prompts = new ArrayList<>();

    private static final String STAGE1_JSON = "{"
            + "\"title\":\"登录成功\",\"precondition\":\"登录页可访问\"," // no-cjk-keep: zh requirement payload feeding the mocked pipeline (business data)
            + "\"steps\":[{\"stepNo\":1,\"description\":\"输入账号密码\",\"isAssert\":0}," // no-cjk-keep: zh step wording (business data)
            + "{\"stepNo\":2,\"description\":\"断言首页\",\"isAssert\":1}]," // no-cjk-keep: zh step wording (business data)
            + "\"expectedResult\":\"跳转首页\",\"priority\":0,\"confidence\":1,\"endType\":\"web\"}"; // no-cjk-keep: zh result wording (business data)

    /** Passes the schema, trips only the plaintext-credential posture family. */
    private static final String STAGE2_PLAINTEXT = "{"
            + "\"version\":\"v2\",\"caseId\":\"key-guide-1\","
            + "\"env\":{\"ENV\":\"dev\",\"PACK\":\"none\",\"DATA\":\"default\"},\"setup\":[],"
            + "\"steps\":[{\"action\":\"input\",\"description\":\"输入登录口令\"," // no-cjk-keep: zh script draft under the style contract (business data)
            + "\"target\":{\"css\":\"#password\",\"chain\":[\"css\"]},\"value\":\"Admin@2026\"},"
            + "{\"action\":\"expect\",\"description\":\"断言跳转首页\"," // no-cjk-keep: zh script draft under the style contract (business data)
            + "\"target\":{\"text\":\"首页\"},\"value\":\"首页\"}]}"; // no-cjk-keep: zh script draft under the style contract (business data)

    /** Other posture families only — the credential guide must not ride along. */
    private static final String STAGE2_OTHER_STYLE = "{"
            + "\"version\":\"v2\",\"caseId\":\"key-guide-2\","
            + "\"env\":{\"ENV\":\"dev\",\"PACK\":\"none\",\"DATA\":\"default\"},\"setup\":[],"
            + "\"steps\":[{\"action\":\"wait\",\"ms\":5000},"
            + "{\"action\":\"click\",\"target\":{\"css\":\"ul > li:nth-child(2)\",\"chain\":[\"css\"]}}]}";

    private static final String STAGE2_CLEAN = "{"
            + "\"version\":\"v2\",\"caseId\":\"key-guide-3\","
            + "\"env\":{\"ENV\":\"dev\",\"PACK\":\"none\",\"DATA\":\"default\"},"
            + "\"setup\":[{\"action\":\"goto\",\"description\":\"打开登录页\"," // no-cjk-keep: zh script draft passing the style contract (business data)
            + "\"target\":{\"url\":\"{{ENV:BASE}}/login\"}}],"
            + "\"steps\":[{\"action\":\"wait\",\"description\":\"等待登录表单出现\"," // no-cjk-keep: zh script draft passing the style contract (business data)
            + "\"target\":{\"css\":\"#username\",\"chain\":[\"css\"]},\"state\":\"visible\"},"
            + "{\"action\":\"expect\",\"description\":\"断言跳转首页\"," // no-cjk-keep: zh script draft passing the style contract (business data)
            + "\"target\":{\"text\":\"首页\"},\"value\":\"首页\"}]}"; // no-cjk-keep: zh script draft passing the style contract (business data)

    private void stubBase() {
        when(llmRouter.route(PROJECT_ID)).thenReturn(GenWiringHarness.ENDPOINT);
        when(coreGateway.getProject(PROJECT_ID)).thenReturn(
                new CoreGateway.ProjectBrief(PROJECT_ID, "keyguide", "zh-CN", 0));
        when(coreGateway.createCase(eq(OPERATOR_ID), any())).thenReturn(
                Map.of("id", NEW_CASE_ID, "caseNo", "CASE-KEYGUIDE-10171"));
        when(coreGateway.getSysConfig(any())).thenReturn(null);
    }

    /** BASE stays defined so the clean draft also clears the save-time gate. */
    private void stubKeySources() {
        when(jdbc.queryForList(contains(ENV_SQL_MARK), any(SqlParameterSource.class),
                eq(String.class)))
                .thenReturn(List.of("{\"params\":{\"BASE\":\"http://x\",\"LOGIN_PWD\":\"s3cret\"}}"));
        when(jdbc.queryForList(contains(DATA_SQL_MARK), any(SqlParameterSource.class),
                eq(String.class)))
                .thenReturn(List.of("login_user"));
    }

    private void stubKeySourceOutage() {
        when(jdbc.queryForList(contains(ENV_SQL_MARK), any(SqlParameterSource.class),
                eq(String.class)))
                .thenThrow(new RuntimeException("door down"));
    }

    private void stubLlm(String... stage2Outputs) {
        int[] idx = {0};
        when(llmChain.chatHandle(any(), eq(PROJECT_ID), any(LlmFallbackNotice.class)))
                .thenAnswer(inv -> {
                    ChatCompletionRequest r = inv.getArgument(0);
                    String content;
                    if (r.messages().get(0).content().contains("STAGE1_CASE_JSON")) {
                        content = STAGE1_JSON;
                    } else {
                        stage2Prompts.add(r.messages().get(1).content());
                        content = stage2Outputs[Math.min(idx[0]++, stage2Outputs.length - 1)];
                    }
                    return new LlmChatHandle(
                            new LlmChatResult(content, "openai", "m", 100, 50, 20L),
                            GenWiringHarness.ENDPOINT);
                });
    }

    private AiGenServiceImpl service() {
        return GenWiringHarness.assembleWithVariableGate(coreGateway, llmChain, llmRouter, keySets);
    }

    private AiGenMessage message() {
        return new AiGenMessage(TASK_ID, PROJECT_ID, OPERATOR_ID, 1, "登录需求", null, null); // no-cjk-keep: zh requirement payload (business data)
    }

    @Test
    void credentialRejectionRevisionCarriesTheRealProjectKeyNames() {
        stubBase();
        stubKeySources();
        stubLlm(STAGE2_PLAINTEXT, STAGE2_CLEAN);

        service().generate(message());

        assertTrue(stage2Prompts.size() >= 2, "a rejected draft must ride a targeted revision");
        String revision = stage2Prompts.get(1);
        assertTrue(revision.contains("PLAINTEXT_CREDENTIAL"),
                "the rejection itself must stay named in the feedback: " + revision);
        assertTrue(revision.contains("LOGIN_PWD"),
                "revision feedback lost the real environment key surface: " + revision);
        assertTrue(revision.contains("login_user"),
                "revision feedback lost the real data-pool key surface: " + revision);
    }

    @Test
    void nonCredentialRevisionKeepsTheFeedbackUnchanged() {
        stubBase();
        stubKeySources();
        stubLlm(STAGE2_OTHER_STYLE, STAGE2_CLEAN);

        service().generate(message());

        assertTrue(stage2Prompts.size() >= 2, "style rejections still ride a revision");
        String revision = stage2Prompts.get(1);
        assertFalse(revision.contains("LOGIN_PWD"),
                "the key surface must not ride revisions for other families: " + revision);
    }

    @Test
    void unreadableKeySourceAddsNoFakeGuideAndKeepsTheRejection() {
        stubBase();
        stubKeySourceOutage();
        stubLlm(STAGE2_PLAINTEXT, STAGE2_CLEAN);

        service().generate(message());

        assertTrue(stage2Prompts.size() >= 2, "the credential rejection still rides a revision");
        String revision = stage2Prompts.get(1);
        assertTrue(revision.contains("PLAINTEXT_CREDENTIAL"),
                "the rejection wording must survive the outage: " + revision);
        assertFalse(revision.contains("login_user"),
                "an unreadable key source must never render a guide: " + revision);
    }
}
