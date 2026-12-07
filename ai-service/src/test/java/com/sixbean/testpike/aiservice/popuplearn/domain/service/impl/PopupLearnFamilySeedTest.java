package com.sixbean.testpike.aiservice.popuplearn.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.AiCallLogWriter;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmFallbackChain;
import com.sixbean.testpike.aiservice.llm.domain.component.ProjectLlmRouter;
import com.sixbean.testpike.aiservice.popuplearn.domain.component.PopupLearnPromptTemplate;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionPromptFamilyReader;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
 * Family wiring proof for the popup-learning face: the face reads its own
 * published vision family while its template route is open and the thread is on
 * the Chinese track, reports the version it used so the ledger can pin it, and
 * keeps its English contract on the English track instead of receiving the
 * Chinese seed. A closed route reads no family at all, and the seed row carries
 * the built-in contract verbatim so an upgraded install sends what it sent
 * before.
 */
class PopupLearnFamilySeedTest {

    private static final Path SEED_MIGRATION = Path.of("..", "db", "migration",
            "V826__vision_prompt_family_popup_and_attribution.sql");

    private static final String FAMILY = "popup-learn-directives";

    private final CoreGateway coreGateway = mock(CoreGateway.class);

    private final VisionPromptFamilyReader reader = new VisionPromptFamilyReader(coreGateway);

    private PopupLearnServiceImpl service() {
        return new PopupLearnServiceImpl(coreGateway, mock(LlmFallbackChain.class),
                mock(AiCallLogWriter.class), new ObjectMapper(), new PopupLearnPromptTemplate(),
                mock(VisionRunRecorder.class), mock(ProjectLlmRouter.class), null, reader);
    }

    private Locale previousLocale;

    @BeforeEach
    void pinChineseTrack() {
        previousLocale = LocaleContextHolder.getLocale();
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
    }

    @AfterEach
    void restoreThreadLocale() {
        LocaleContextHolder.setLocale(previousLocale);
    }

    @Test
    void publishedFamilyBecomesTheHeadAndCarriesItsVersion() {
        when(coreGateway.getSysConfig(PopupLearnServiceImpl.KEY_DIRECTIVES_ENABLED)).thenReturn("1");
        when(coreGateway.promptTemplateLatestByStatus(FAMILY, "vision", 2))
                .thenReturn(familyRow(5, "family wording for popup rules"));

        VisionPromptFamilyReader.ResolvedFamily head = service().resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_FAMILY, head.source());
        assertEquals("5", head.promptVersion(), "the ledger must pin the family version sent");
        assertTrue(head.head().contains("family wording for popup rules"), head.head());
    }

    @Test
    void closedRouteReadsNoFamilyAndPinsNoVersion() {
        when(coreGateway.getSysConfig(PopupLearnServiceImpl.KEY_DIRECTIVES_ENABLED)).thenReturn("0");

        VisionPromptFamilyReader.ResolvedFamily head = service().resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_BUILTIN, head.source());
        assertNull(head.promptVersion(), "a built-in head names no family version");
        assertTrue(head.head().contains("你是移动端自动化测试的弹窗模式分析助手"), head.head());
        verify(coreGateway, never()).promptTemplateLatestByStatus(FAMILY, "vision", 2);
    }

    @Test
    void englishTrackKeepsItsOwnContractAndReadsNoChineseFamily() {
        LocaleContextHolder.setLocale(Locale.US);
        when(coreGateway.getSysConfig(PopupLearnServiceImpl.KEY_DIRECTIVES_ENABLED)).thenReturn("1");

        VisionPromptFamilyReader.ResolvedFamily head = service().resolvePromptFamily();

        assertEquals(VisionPromptFamilyReader.SOURCE_LEGACY, head.source());
        assertNull(head.promptVersion());
        assertTrue(head.head().contains("popup-pattern analyst"), head.head());
        verify(coreGateway, never()).promptTemplateLatestByStatus(FAMILY, "vision", 2);
    }

    @Test
    void seedRowCarriesTheBuiltinContractVerbatim() throws IOException {
        String sql = Files.readString(SEED_MIGRATION);
        List<String> bodies = dollarQuotedBodies(sql);

        assertEquals(2, bodies.size(), "one published row per face in this seed");
        assertEquals(PopupLearnPromptTemplate.SYSTEM, bodies.get(0),
                "the popup-learn family must carry the built-in contract verbatim");
        assertTrue(sql.contains("'" + FAMILY + "', 'vision', 1"), sql);
    }

    private static CoreGateway.PromptTemplateBrief familyRow(int version, String content) {
        return new CoreGateway.PromptTemplateBrief(1L, FAMILY, "vision", version, content, 2);
    }
}
