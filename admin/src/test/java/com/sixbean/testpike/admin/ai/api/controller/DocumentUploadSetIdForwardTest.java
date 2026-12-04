package com.sixbean.testpike.admin.ai.api.controller;

import com.sixbean.testpike.admin.ai.app.service.ExtractionEventStreamBridge;
import com.sixbean.testpike.admin.aichat.app.component.SseWindowSettings;
import com.sixbean.testpike.admin.ai.infrastructure.remote.client.CoreDocumentClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The admin upload door forwards the optional document-set id to the single core
 * upload gate. The facade must not re-check ownership itself (one verdict source:
 * DocSetService.requireSetForUpload inside core) — it only carries what the caller
 * declared, and a missing id stays null so the document lives on its own.
 */
class DocumentUploadSetIdForwardTest {

    private final CoreDocumentClient client = mock(CoreDocumentClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final DocumentController controller = new DocumentController(client, guard,
            mock(ExtractionEventStreamBridge.class), mock(SseWindowSettings.class),
            mock(com.sixbean.testpike.admin.auth.infrastructure.remote.client.ConfigValueClient.class));

    @BeforeEach
    void login() {
        UserContext.set(new CurrentUser(7L, "u", "名", "部", List.of("TEST_LEAD"), 0L, null));
    }

    @AfterEach
    void logout() {
        UserContext.clear();
    }

    private MultipartFile stubFile() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.getBytes()).thenReturn("payload".getBytes());
        when(file.getOriginalFilename()).thenReturn("spec.pdf");
        return file;
    }

    @Test
    void uploadForwardsDeclaredSetIdToCoreGate() throws Exception {
        controller.upload(11L, null, 77L, stubFile());
        verify(client).upload(eq(11L), any(byte[].class), eq("spec.pdf"), isNull(), eq(77L));
    }

    @Test
    void uploadWithoutSetIdForwardsNullAndKeepsStandaloneSemantics() throws Exception {
        controller.upload(11L, null, null, stubFile());
        verify(client).upload(eq(11L), any(byte[].class), eq("spec.pdf"), isNull(), isNull());
    }
}
