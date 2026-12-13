package com.sixbean.testpike.aiservice.perfdraft.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.perfdraft.domain.component.PerfDraftPromptTemplate;
import com.sixbean.testpike.aiservice.support.LocaleClauseProbe;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;

/**
 * Output-language clause seam for the load-test drafting head :
 * the drafting system prompt must carry the shared directive clause exactly
 * once per assembly, following the thread locale the HTTP sync path bound
 * from X-Locale, so drafted step sentences follow the UI language of the
 * originating wizard request. With the governance key retired and no template
 * row in the bare mock, the always-on door degrades to the built-in contract,
 * pinning only the clause behaviour — the contract bytes keep their own
 * shape, the locale track only decides the answer language (same door as
 * rows 14, 15 and 16).
 */
class PerfDraftLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final PerfDraftServiceImpl service = new PerfDraftServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            mock(AiCallLogWriter.class), new ObjectMapper(),
            new PerfDraftPromptTemplate(new ObjectMapper()));

    private String draftHeadBoundTo(String localeTag) {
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
