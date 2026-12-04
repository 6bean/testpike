package com.sixbean.testpike.aiservice.spec.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.support.LocaleClauseProbe;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Output-language clause seam for the channel-B spec-extraction head: the
 * extraction system prompt must carry the
 * shared directive clause exactly once per assembly, following the thread
 * locale the MQ consumer bound from the message, so drafted endpoint titles
 * and descriptions follow the originating request language. The built-in
 * contract bytes and the recall block keep their own shape — the locale
 * track only decides the answer language (same door as rows 14 and 15).
 */
class SpecDraftExtractLocaleClauseTest {

    private final CoreGateway coreGateway = mock(CoreGateway.class);
    private final SpecDraftExtractServiceImpl service = new SpecDraftExtractServiceImpl(
            coreGateway, mock(LlmFallbackChain.class), mock(ProjectLlmRouter.class),
            new ObjectMapper(), null);

    private String extractHeadBoundTo(String localeTag) {
        // Governance key closed = built-in contract head, so this suite pins
        // only the clause behaviour without template rows.
        when(coreGateway.getSysConfig(anyString())).thenReturn("0");
        return LocaleClauseProbe.headBoundTo(localeTag, service::behaviorDirectivesHead);
    }

    @Test
    void englishThreadAppendsExactlyOneEnglishClause() {
        LocaleClauseProbe.assertExactlyOneClause(extractHeadBoundTo("en-US"), LocaleClauseProbe.ENGLISH_TRACK);
    }

    @Test
    void chineseThreadAppendsExactlyOneChineseClause() {
        LocaleClauseProbe.assertExactlyOneClause(extractHeadBoundTo("zh-CN"), LocaleClauseProbe.CHINESE_TRACK);
    }

    @Test
    void unboundThreadFallsBackToTheChineseDefaultTrack() {
        LocaleClauseProbe.assertExactlyOneClause(extractHeadBoundTo(null), LocaleClauseProbe.CHINESE_TRACK);
    }
}
