package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.ByteArrayOutputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Scanned-PDF raster route (server-side decision segment): a PDF whose
 * text layer is near-empty must NOT be rejected inside the upload request
 * while the route is switched on — the row rides the same async transcription
 * channel as image documents (status 0 + fresh generation token + original in
 * storage + one dispatch after commit). The legacy rejection sentence stays
 * verbatim as the terminal guidance when the route is switched off, and an
 * over-cap file is rejected naming the real page count and the cap.
 * <p>Real dev database; the config reader is a spy over the REAL bean so a
 * per-test override never mutates the shared factory keys.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class ScannedPdfParseRoutingTest {

    @Autowired
    private DocumentService documentService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    /**
     * Spy over the real config reader so per-test routing switches (for example
     * the scanned-pdf parse route) can be stubbed and verified while the live
     * read path still runs against the real store between stub invocations.
     */
    @MockitoSpyBean
    private SystemConfigReader systemConfigReader;

    @MockitoSpyBean
    private AiGenPublisher aiGenPublisher;

    private Long createdProjectId;

    private long createProject() {
        createdProjectId = ScratchProjectCleanup.createScratchProject(projectService, "扫描PDF路由项目");
        return createdProjectId;
    }

    /** Real PDFBox-produced PDF: {@code pages} pages each showing {@code chars} ASCII chars. */
    private static byte[] pdfBytes(int pages, int charsPerPage) throws Exception {
        try (PDDocument doc = new PDDocument()) {
            for (int p = 0; p < pages; p++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                if (charsPerPage > 0) {
                    try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                        cs.beginText();
                        cs.setFont(PDType1Font.HELVETICA, 8);
                        cs.newLineAtOffset(40, 700);
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < charsPerPage; i++) {
                            sb.append((char) ('a' + (i % 26)));
                        }
                        cs.showText(sb.toString());
                        cs.endText();
                    }
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    private Map<String, Object> row(long id) {
        return jdbcTemplate.queryForMap(
                "SELECT status, parse_token, storage_key, error_msg, chunk_count"
                        + " FROM tp_document WHERE id = ?", id);
    }

    @AfterEach
    void tearDown() {
        reset(systemConfigReader);
        ScratchProjectCleanup.deleteProjectCascade(jdbcTemplate, createdProjectId);
    }

    @Test
    void textlessPdfWithRouteOnRidesAsyncTranscriptionInsteadOfRejecting() throws Exception {
        long projectId = createProject();
        // 3 pages x 10 chars = 30 effective chars < 3 x 1000 x 0.05 = 150 → textless.
        DocumentInfo doc = documentService.upload(1L, projectId,
                "扫描件.pdf", pdfBytes(3, 10), null);

        Map<String, Object> r = row(doc.id());
        assertEquals(0, ((Number) r.get("status")).intValue(),
                "textless PDF with the route enabled must wait at status 0, not reject");
        assertNotNull(r.get("parse_token"), "routing mints a fresh generation token");
        assertNotNull(r.get("storage_key"), "the PDF original must be reachable for rasterization");

        ArgumentCaptor<AiDocImageParseMessage> dispatch =
                ArgumentCaptor.forClass(AiDocImageParseMessage.class);
        verify(aiGenPublisher, times(1)).publishImageParse(dispatch.capture());
        assertEquals(doc.id(), dispatch.getValue().documentId(),
                "the dispatch names exactly this document generation");
    }

    @Test
    void textlessPdfWithRouteOffKeepsLegacyBehaviourWithoutDispatch() throws Exception {
        long projectId = createProject();
        org.mockito.Mockito.doReturn(false)
                .when(systemConfigReader)
                .getBoolean(eq("ai.doc.scanned-pdf-raster.enabled"), anyBoolean());

        // Same 3 x 10 chars fixture: with the route off this is exactly the
        // pre-batch behaviour — the little garbage text chunks synchronously,
        // no async ride, no rejection.
        DocumentInfo doc = documentService.upload(1L, projectId,
                "扫描件关闭.pdf", pdfBytes(3, 10), null);

        Map<String, Object> r = row(doc.id());
        assertEquals(1, ((Number) r.get("status")).intValue(),
                "route switched off must keep the legacy synchronous outcome unchanged");
        verify(aiGenPublisher, never()).publishImageParse(any());
    }

    @Test
    void textlessPdfOverPageCapRejectsNamingRealCountAndCap() throws Exception {
        long projectId = createProject();
        org.mockito.Mockito.doReturn(2)
                .when(systemConfigReader)
                .getInt(eq("ai.doc.pdf.raster-max-pages"), anyInt());

        DocumentInfo doc = documentService.upload(1L, projectId,
                "扫描件超限.pdf", pdfBytes(3, 10), null);

        Map<String, Object> r = row(doc.id());
        assertEquals(2, ((Number) r.get("status")).intValue());
        String reason = String.valueOf(r.get("error_msg"));
        assertTrue(reason.contains("3") && reason.contains("2"),
                "over-cap rejection must name the real page count and the cap: " + reason);
        assertTrue(reason.contains("ai.doc.pdf.raster-max-pages"),
                "rejection must point at the tunable key: " + reason);
        verify(aiGenPublisher, never()).publishImageParse(any());
    }

    @Test
    void pdfWithRealTextStillParsesSynchronouslyWithoutDispatch() throws Exception {
        long projectId = createProject();
        // 2 pages x 400 chars = 800 effective chars >= 2 x 1000 x 0.05 = 100 → real text.
        DocumentInfo doc = documentService.upload(1L, projectId,
                "文字层.pdf", pdfBytes(2, 400), null);

        Map<String, Object> r = row(doc.id());
        assertEquals(1, ((Number) r.get("status")).intValue(),
                "a text-bearing PDF keeps the synchronous parse (regression guard)");
        assertTrue(((Number) r.get("chunk_count")).intValue() >= 1);
        verify(aiGenPublisher, never()).publishImageParse(any());
    }
}
