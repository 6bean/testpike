package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.domain.component.StepVariableKeySets;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.common.mq.AiGenMessage;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Save-time template-variable gate: a generated step whose {@code {{ENV:key}}}
 * or {@code {{DATA:key}}} does not exist in the project's real key sets is
 * refused before the case row is written, and the refusal names every rejected
 * token. Three postures are pinned here — refused (undefined reference), passed
 * (every key resolves), and honestly skipped (read source unreachable or gate
 * slot absent), because a silent skip and a fake pass look identical from the
 * outside.
 * <p>
 * L2 stance: the JDBC read gate and the core gateway are mocks (infrastructure
 * only); the contract, the body cleaner and the generation chain are real.
 */
class AiGenServiceImplTemplateVariableWiringTest {

    private static final long TASK_ID = 873L;
    private static final long PROJECT_ID = 3L;
    private static final long OPERATOR_ID = 11L;
    private static final long NEW_CASE_ID = 8731L;

    private static final String ENV_SQL_MARK = "tp_project_env";
    private static final String DATA_SQL_MARK = "tp_data_pool_item";

    private final CoreGateway coreGateway = GenWiringHarness.mockCoreGateway();
    private final LlmFallbackChain llmChain = GenWiringHarness.mockLlmChain();
    private final ProjectLlmRouter llmRouter = GenWiringHarness.mockLlmRouter();
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final StepVariableKeySets keySets = new StepVariableKeySets(jdbc);
    private final List<String> stage1Prompts = new ArrayList<>();

    private static String draft(String stepWording) {
        return "{\"title\":\"Login\",\"precondition\":\"login page reachable\","
                + "\"steps\":[{\"stepNo\":1,\"description\":\"" + stepWording + "\",\"isAssert\":0}],"
                + "\"expectedResult\":\"home page\",\"priority\":0,\"confidence\":1,\"endType\":\"web\"}";
    }

    private AiGenMessage message() {
        return new AiGenMessage(TASK_ID, PROJECT_ID, OPERATOR_ID, 1, "login requirement", null, null);
    }

    private void stubRouting() {
        when(llmRouter.route(PROJECT_ID)).thenReturn(GenWiringHarness.ENDPOINT);
        when(coreGateway.getProject(PROJECT_ID)).thenReturn(
                new CoreGateway.ProjectBrief(PROJECT_ID, "variable", "zh-CN", 0));
        when(coreGateway.createCase(eq(OPERATOR_ID), any())).thenReturn(
                Map.of("id", NEW_CASE_ID, "caseNo", "TC-variable-8731"));
        when(coreGateway.getSysConfig(any())).thenReturn(null);
    }

    private void stubKeySources(List<String> envConfigs, List<String> dataNames) {
        when(jdbc.queryForList(contains(ENV_SQL_MARK), any(SqlParameterSource.class), eq(String.class)))
                .thenReturn(envConfigs);
        when(jdbc.queryForList(contains(DATA_SQL_MARK), any(SqlParameterSource.class), eq(String.class)))
                .thenReturn(dataNames);
    }

    private AiGenServiceImpl serviceWithGate() {
        return GenWiringHarness.assembleWithVariableGate(coreGateway, llmChain, llmRouter, keySets);
    }

    private static List<String> envRow(String... keys) {
        StringBuilder params = new StringBuilder("{\"params\":{");
        for (int i = 0; i < keys.length; i++) {
            if (i > 0) {
                params.append(',');
            }
            params.append('"').append(keys[i]).append("\":\"v\"");
        }
        params.append("}}");
        return List.of(params.toString());
    }

    @Test
    void undefinedEnvironmentKeyRefusesBeforeAnyCaseIsWritten() {
        stubRouting();
        stubKeySources(envRow("HOME_URL"), List.of());
        GenWiringHarness.stubStage1Drafts(llmChain, PROJECT_ID, stage1Prompts,
                draft("open {{ENV:LOGIN_URL}} then assert home"));

        serviceWithGate().generate(message());

        verify(coreGateway).markFailed(eq(TASK_ID), eq("TEMPLATE_VARIABLE_UNDEFINED"),
                contains("{{ENV:LOGIN_URL}}"));
        verify(coreGateway, never()).createCase(anyLong(), any());
        verify(coreGateway).createNotification(eq(OPERATOR_ID), eq(PROJECT_ID),
                eq("AI_GEN_FAILED"), any(), contains("{{ENV:LOGIN_URL}}"), eq("ai-gen-variable:" + TASK_ID));
    }

    @Test
    void undefinedDataKeyRefusesWithItsOwnToken() {
        stubRouting();
        stubKeySources(envRow("HOME_URL"), List.of("existing_user"));
        GenWiringHarness.stubStage1Drafts(llmChain, PROJECT_ID, stage1Prompts,
                draft("fill user {{DATA:missing_user}}"));

        serviceWithGate().generate(message());

        verify(coreGateway).markFailed(eq(TASK_ID), eq("TEMPLATE_VARIABLE_UNDEFINED"),
                contains("{{DATA:missing_user}}"));
        verify(coreGateway, never()).createCase(anyLong(), any());
    }

    @Test
    void fabricatedDialectRefusesEvenWhenBothSourcesAreReadable() {
        stubRouting();
        stubKeySources(envRow("HOME_URL"), List.of("user_name"));
        GenWiringHarness.stubStage1Drafts(llmChain, PROJECT_ID, stage1Prompts,
                draft("click {{LOCATOR:login_button}}"));

        serviceWithGate().generate(message());

        verify(coreGateway).markFailed(eq(TASK_ID), eq("TEMPLATE_VARIABLE_UNDEFINED"),
                contains("LOCATOR"));
        verify(coreGateway, never()).createCase(anyLong(), any());
    }

    @Test
    void resolvableReferencesPersistTheCase() {
        stubRouting();
        stubKeySources(envRow("HOME_URL", "LOGIN_URL"), List.of("user_name"));
        GenWiringHarness.stubStage1Drafts(llmChain, PROJECT_ID, stage1Prompts,
                draft("open {{ENV:LOGIN_URL}} and fill {{DATA:user_name}}"));

        serviceWithGate().generate(message());

        verify(coreGateway).createCase(eq(OPERATOR_ID), any());
        verify(coreGateway, never()).markFailed(eq(TASK_ID), eq("TEMPLATE_VARIABLE_UNDEFINED"), any());
    }

    @Test
    void unreachableKeySourceKeepsTheLegacyRun() {
        stubRouting();
        when(jdbc.queryForList(contains(ENV_SQL_MARK), any(SqlParameterSource.class), eq(String.class)))
                .thenThrow(new org.springframework.jdbc.BadSqlGrammarException(
                        "read", "sql", new java.sql.SQLException("source down")));
        GenWiringHarness.stubStage1Drafts(llmChain, PROJECT_ID, stage1Prompts,
                draft("open {{ENV:LOGIN_URL}}"));

        serviceWithGate().generate(message());

        assertEquals(1, stage1Prompts.size(), "an outage must not trigger a regeneration round");
        verify(coreGateway).createCase(eq(OPERATOR_ID), any());
    }

    @Test
    void absentGateSlotSkipsTheCheckInsteadOfFakingIt() {
        stubRouting();
        GenWiringHarness.stubStage1Drafts(llmChain, PROJECT_ID, stage1Prompts,
                draft("open {{ENV:LOGIN_URL}}"));
        AiGenServiceImpl legacy = GenWiringHarness.assemble(coreGateway, llmChain, llmRouter,
                null, null);

        legacy.generate(message());

        verify(jdbc, never()).queryForList(any(String.class), any(SqlParameterSource.class), any());
        verify(coreGateway).createCase(eq(OPERATOR_ID), any());
        assertTrue(stage1Prompts.get(0).length() > 0);
    }
}
