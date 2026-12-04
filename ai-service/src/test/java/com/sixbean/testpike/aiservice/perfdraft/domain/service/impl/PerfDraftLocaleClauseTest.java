package com.sixbean.testpike.aiservice.perfdraft.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.perfdraft.domain.component.PerfDraftPromptTemplate;
import com.sixbean.testpike.aiservice.support.LocaleClauseProbe;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause seam for the load-test drafting head :
 * the drafting system prompt must carry the shared directive clause exactly
 * once per assembly, following the thread locale the HTTP sync path bound
 * from X-Locale, so drafted step sentences follow the UI language of the
 * originating wizard request. The built-in contract bytes keep their own
 * shape — the locale track only decides the answer language (same door as
 * rows 14, 15 and 16).
 */
class PerfDraftLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final PerfDraftServiceImpl service = new PerfDraftServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            mock(AiCallLogWriter.class), new ObjectMapper(),
            new PerfDraftPromptTemplate(new ObjectMapper()));

    private String draftHeadBoundTo(String localeTag) {
        // Governance key closed = built-in contract head, so this suite pins
        // only the clause behaviour without template rows.
        when(coreGateway.getSysConfig(anyString())).thenReturn("0");
        return LocaleClauseProbe.headBoundTo(localeTag, service::behaviorDirectivesHead);
    }

    @Test
    void englishThreadAppendsExactlyOneEnglishClause() {
        LocaleClauseProbe.assertExactlyOneClause(draftHeadBoundTo("en-US"), LocaleClauseProbe.ENGLISH_TRACK);
    }

    @Test
    void chineseThreadAppendsExactlyOneChineseClause() {
        LocaleClauseProbe.assertExactlyOneClause(draftHeadBoundTo("zh-CN"), LocaleClauseProbe.CHINESE_TRACK);
    }

    @Test
    void unboundThreadFallsBackToTheChineseDefaultTrack() {
        LocaleClauseProbe.assertExactlyOneClause(draftHeadBoundTo(null), LocaleClauseProbe.CHINESE_TRACK);
    }
}
