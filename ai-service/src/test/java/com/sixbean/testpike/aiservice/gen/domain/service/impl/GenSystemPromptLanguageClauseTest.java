package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.domain.component.CaseJsonParser;
import com.sixbean.testpike.aiservice.gen.domain.component.CoverageChecker;
import com.sixbean.testpike.aiservice.gen.domain.component.PriorityRule;
import com.sixbean.testpike.aiservice.gen.domain.component.ScriptLimitResolver;
import com.sixbean.testpike.aiservice.gen.domain.component.SelfCheckValidator;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.llm.domain.component.SkillStage;
import com.sixbean.testpike.common.config.LocaleThreadScope;
import com.sixbean.testpike.common.mq.AiGenMessage;
import com.sixbean.testpike.common.util.ActionJsonValidator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * The generation
 * prefixes sent outside the stage1 template assembly — the stage-2 script
 * system (SCRIPT_GEN / REPAIR_LOOP families) — must carry exactly one
 * output-language clause following the request locale that crossed the
 * broker on the message, with the frozen head bytes untouched for the
 * provider prompt-cache economy. The stage1 seam itself is covered by
 * {@link AiGenStage1LocaleClauseTest} (main-chain single source, R40), so
 * nothing here re-asserts it.
 */
class GenSystemPromptLanguageClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);

    private final AiGenServiceImpl service = new AiGenServiceImpl(
            mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class), coreGateway,
            new ObjectMapper(), new CaseJsonParser(new ObjectMapper()), new SelfCheckValidator(),
            new CoverageChecker(), new PriorityRule(), new ActionJsonValidator(),
            new ScriptLimitResolver(coreGateway));

    private static final AiGenMessage MESSAGE =
            new AiGenMessage(1L, 2L, 3L, 1, "requirement text", null, null);

    private static int occurrences(String text, String needle) {
        int count = 0;
        for (int i = text.indexOf(needle); i >= 0; i = text.indexOf(needle, i + needle.length())) {
            count++;
        }
        return count;
    }

    @Test
    void englishTrackStage2PrefixCarriesExactlyOneClause() {
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("en-US")) {
            String system = service.composeStage2System(MESSAGE, null, SkillStage.SCRIPT_GEN);
            assertTrue(system.startsWith("你是测试脚本专家"), // no-cjk-keep: frozen head bytes under assertion
                    "frozen script-expert head must keep its original bytes");
            assertEquals(1, occurrences(system, "Output language:"),
                    "one shared clause marker exactly once per assembly");
            assertEquals(1, occurrences(system, "answer this turn in English (en-US)"),
                    "english track must tail exactly one language clause");
        }
    }

    @Test
    void chineseTrackStage2PrefixCarriesExactlyOneClause() {
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("zh-CN")) {
            String system = service.composeStage2System(MESSAGE, null, SkillStage.SCRIPT_GEN);
            assertEquals(1, occurrences(system, "answer this turn in Chinese (zh-CN)"),
                    "chinese track must tail exactly one language clause");
            assertEquals(0, occurrences(system, "answer this turn in English"));
        }
    }

    @Test
    void unknownTagBindsTheChineseTrackThroughTheCanonicalDoor() {
        // Production reality: the consumer always binds the message-carried
        // tag, and unsupported tags normalise to Chinese at the DTO door —
        // the repair-loop prefix must then ride exactly one Chinese clause.
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("fr-FR")) {
            String system = service.composeStage2System(MESSAGE, null, SkillStage.REPAIR_LOOP);
            assertEquals(1, occurrences(system, "answer this turn in Chinese (zh-CN)"),
                    "an unsupported tag falls to the Chinese track, never no clause");
            assertEquals(0, occurrences(system, "answer this turn in English"));
        }
    }

    @Test
    void messageLocaleRidesTheWireAndLegacyShapesDefaultToChinese() {
        assertEquals("zh-CN", MESSAGE.locale(),
                "legacy 7-arg payload keeps today's Chinese default on the wire");
        assertEquals("en-US", new AiGenMessage(1L, 2L, 3L, 1, "r", null, null, 0, "en-US").locale());
        assertEquals("zh-CN", new AiGenMessage(1L, 2L, 3L, 1, "r", null, null, 0, "fr-FR").locale(),
                "unsupported tags normalise through the single canonical door");
    }
}
