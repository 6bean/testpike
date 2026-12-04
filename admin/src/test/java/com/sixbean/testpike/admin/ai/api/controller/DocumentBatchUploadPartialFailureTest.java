package com.sixbean.testpike.admin.ai.api.controller;

import com.sixbean.testpike.admin.ai.api.dto.DocumentBatchFailureView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentBatchUploadView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentInfoView;
import com.sixbean.testpike.admin.ai.app.service.ExtractionEventStreamBridge;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreDocumentClient;
import com.sixbean.testpike.admin.aichat.app.component.SseWindowSettings;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.auth.infrastructure.remote.client.ConfigValueClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Batch document upload keeps every accepted file and names each rejected one.
 *
 * The one-shot rejection rule (partial failure must not void the whole batch)
 * drives this contract: the endpoint loops the single verified upload pipeline,
 * collects per-file outcomes, and reports {index, fileName, reason, messageKey}
 * for each failure so the UI can offer a per-file retry. Request-shape
 * violations (empty batch, carried count above the hot update.batch.max-files
 * limit) reject the whole call upfront and name the limit plus the carried
 * count, never a bare "too many files".
 */
class DocumentBatchUploadPartialFailureTest {

    private final CoreDocumentClient client = mock(CoreDocumentClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final ConfigValueClient config = mock(ConfigValueClient.class);
    private final DocumentController controller = new DocumentController(client, guard,
            mock(ExtractionEventStreamBridge.class), mock(SseWindowSettings.class), config);

    @BeforeEach
    void login() {
        UserContext.set(new CurrentUser(7L, "u", "Name", "Dept", List.of("TEST_LEAD"), 0L, null));
    }

    @AfterEach
    void logout() {
        UserContext.clear();
    }

    private MultipartFile file(String name) throws Exception {
        MultipartFile f = mock(MultipartFile.class);
        when(f.getBytes()).thenReturn("payload".getBytes());
        when(f.getOriginalFilename()).thenReturn(name);
        return f;
    }

    private static DocumentInfoView doc(long id, String name) {
        return new DocumentInfoView(id, 11L, name, "pdf", "hash", 7L, "storage-key",
                2, 0, null, null, true, true, true, 0, null, null, null, 77L);
    }

    @Test
    void batchUploadKeepsGoodFilesAndNamesEachRejectedFile() throws Exception {
        when(config.getValue("upload.batch.max-files", "50")).thenReturn("50");
        AtomicLong seq = new AtomicLong();
        when(client.upload(eq(11L), any(byte[].class), any(), eq("TEST_SPEC"), eq(77L)))
                .thenAnswer(invocation -> {
                    String name = invocation.getArgument(2);
                    if ("broken.pdf".equals(name)) {
                        throw new ServiceException(
                                "File exceeds the per-document size limit (50MB): split it or raise ai.doc.max-size-mb in System Settings",
                                BizErrorCode.VALIDATION_ERROR)
                                .withMessageKey("doc.upload.sizeExceeded", 50);
                    }
                    return doc(seq.incrementAndGet(), name);
                });

        DocumentBatchUploadView view = controller.uploadBatch(11L, "TEST_SPEC", 77L,
                new MultipartFile[]{file("a.pdf"), file("broken.pdf"), file("b.pdf"),
                        file("c.pdf"), file("d.pdf")}).getData();

        assertEquals(5, view.total());
        assertEquals(4, view.successCount());
        assertEquals(1, view.failureCount());
        assertEquals(4, view.documents().size());
        DocumentBatchFailureView failure = view.failures().get(0);
        assertEquals(2, failure.index());
        assertEquals("broken.pdf", failure.fileName());
        assertTrue(failure.reason().contains("50MB"), failure.reason());
        assertEquals("doc.upload.sizeExceeded", failure.messageKey());
        // One write-door check for the whole batch, not one per file.
        verify(guard, times(1)).assertCanWriteRequirement(any(), eq(11L));
    }

    @Test
    void batchAboveHotLimitIsRejectedNamingLimitAndCarriedCount() throws Exception {
        when(config.getValue("upload.batch.max-files", "50")).thenReturn("2");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.uploadBatch(11L, null, null,
                        new MultipartFile[]{file("a.pdf"), file("b.pdf"), file("c.pdf")}));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("upload.batch.max-files"), ex.getMessage());
        assertTrue(ex.getMessage().contains("2"), ex.getMessage());
        assertTrue(ex.getMessage().contains("3"), ex.getMessage());
        verifyNoInteractions(client);
    }

    @Test
    void emptyBatchIsRejectedWithActionableGuidance() {
        when(config.getValue("upload.batch.max-files", "50")).thenReturn("50");
        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.uploadBatch(11L, null, null, new MultipartFile[]{}));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("at least one file"), ex.getMessage());
        verifyNoInteractions(client);
    }

    @Test
    void blankHotConfigValueFallsBackToShippedDefault() throws Exception {
        when(config.getValue("upload.batch.max-files", "50")).thenReturn("   ");
        AtomicLong seq = new AtomicLong();
        when(client.upload(eq(11L), any(byte[].class), any(), any(), any()))
                .thenAnswer(invocation -> doc(seq.incrementAndGet(), invocation.getArgument(2)));

        DocumentBatchUploadView view = controller.uploadBatch(11L, null, null,
                new MultipartFile[]{file("a.pdf")}).getData();
        assertEquals(1, view.successCount());
        assertEquals(0, view.failureCount());
    }
}
