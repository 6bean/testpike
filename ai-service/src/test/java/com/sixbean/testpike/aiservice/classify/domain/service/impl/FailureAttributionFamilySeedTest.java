package com.sixbean.testpike.aiservice.classify.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.classify.domain.component.FailureClassifyPromptTemplate;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static com.sixbean.testpike.aiservice.vision.domain.component.VisionSeedSqlBodies.dollarQuotedBodies;

/**
 * Family wiring proof for the failure-attribution face: the face reads its own
 * published vision family while its template route is open, reports the
 * version it used so the ledger can pin it, and names no version when it fell
 * back. The seed row carries the built-in contract verbatim.
 */
class FailureAttributionFamilySeedTest {

    private static final Path SEED_MIGRATION = Path.of("..", "db", "migration",
            "V826__vision_prompt_family_popup_and_attribution.sql");

    private static final String FAMILY = "failure-attribution-directives";

    private final CoreGateway coreGateway = mock(CoreGateway.class);

    private final VisionPromptFamilyReader reader = new VisionPromptFamilyReader(coreGateway);

    private FailureClassifyServiceImpl service() {
        return new FailureClassifyServiceImpl(coreGateway, mock(LlmFallbackChain.class),
                mock(ProjectLlmRouter.class), mock(AiCallLogWriter.class), new ObjectMapper(),
                new FailureClassifyPromptTemplate(), mock(VisionRunRecorder.class), reader);
    }

    @Test
    void publishedFamilyBecomesTheHeadAndCarriesItsVersion() {
        when(coreGateway.getSysConfig(FailureClassifyServiceImpl.KEY_DIRECTIVES_ENABLED))
                .thenReturn("1");
        when(coreGateway.promptTemplateLatestByStatus(FAMILY, "vision", 2))
                .thenReturn(new CoreGateway.PromptTemplateBrief(1L, FAMILY, "vision", 4,
                        "family wording for attribution", 2));

        VisionPromptFamilyReader.ResolvedFamily head = service().resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_FAMILY, head.source());
        assertEquals("4", head.promptVersion(), "the ledger must pin the family version sent");
        assertTrue(head.head().contains("family wording for attribution"), head.head());
    }

    @Test
    void closedRouteReadsNoFamilyAndPinsNoVersion() {
        when(coreGateway.getSysConfig(FailureClassifyServiceImpl.KEY_DIRECTIVES_ENABLED))
                .thenReturn("0");

        VisionPromptFamilyReader.ResolvedFamily head = service().resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_BUILTIN, head.source());
        assertNull(head.promptVersion(), "a built-in head names no family version");
        assertTrue(head.head().contains("你是测试执行失败归因助手"), head.head());
        verify(coreGateway, never()).promptTemplateLatestByStatus(FAMILY, "vision", 2);
    }

    @Test
    void seedRowCarriesTheBuiltinContractVerbatim() throws IOException {
        String sql = Files.readString(SEED_MIGRATION);
        List<String> bodies = dollarQuotedBodies(sql);

        assertEquals(2, bodies.size(), "one published row per face in this seed");
        assertEquals(FailureClassifyPromptTemplate.SYSTEM, bodies.get(1),
                "the failure-attribution family must carry the built-in contract verbatim");
        assertTrue(sql.contains("'" + FAMILY + "', 'vision', 1"), sql);
    }
}
