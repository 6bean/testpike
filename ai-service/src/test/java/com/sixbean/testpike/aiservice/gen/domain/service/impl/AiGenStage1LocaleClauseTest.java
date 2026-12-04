package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.support.LocaleClauseProbe;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause seam for the main generation head: the stage-1
 * system head must append the shared directive clause
 * exactly once per assembly, following the thread locale the MQ consumer
 * bound from the message. The clause track is independent of the per-task
 * business language line (defaultLang), which keeps its own bytes — a zh-TW
 * project queried from an English UI still gets the English answer clause.
 */
class AiGenStage1LocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final AiGenServiceImpl service = new AiGenServiceImpl(
            mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class), coreGateway,
            new ObjectMapper(), null, null, null, null, null, null);

    private String headBoundTo(String localeTag, String businessLang) {
        // Governance key closed = built-in contract head, so this suite pins
        // only the clause behaviour without template rows.
        when(coreGateway.getSysConfig(AiGenServiceImpl.KEY_STAGE1_DIRECTIVES_ENABLED))
                .thenReturn("0");
        return LocaleClauseProbe.headBoundTo(localeTag,
                () -> service.stage1DirectivesHead(businessLang));
    }

    @Test
    void englishThreadAppendsExactlyOneEnglishClause() {
        String head = headBoundTo("en-US", "zh-CN");
        LocaleClauseProbe.assertExactlyOneClause(head, LocaleClauseProbe.ENGLISH_TRACK);
        assertTrue(head.contains("简体中文"), "business language line untouched: " + head);
    }

    @Test
    void chineseThreadAppendsExactlyOneChineseClause() {
        String head = headBoundTo("zh-CN", "zh-TW");
        LocaleClauseProbe.assertExactlyOneClause(head, LocaleClauseProbe.CHINESE_TRACK);
        assertTrue(head.contains("繁体中文"), "business language line untouched: " + head);
    }

    @Test
    void unboundThreadFallsBackToTheChineseDefaultTrack() {
        LocaleClauseProbe.assertExactlyOneClause(headBoundTo(null, "zh-CN"), LocaleClauseProbe.CHINESE_TRACK);
    }
}
