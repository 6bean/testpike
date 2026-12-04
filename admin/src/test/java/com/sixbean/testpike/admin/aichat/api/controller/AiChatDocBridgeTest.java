package com.sixbean.testpike.admin.aichat.api.controller;

import com.sixbean.testpike.admin.aichat.api.dto.ChatDocView;
import com.sixbean.testpike.admin.aichat.infrastructure.remote.client.CoreChatDocClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.storage.Upload;
import com.sixbean.testpike.common.storage.UploadChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Chat document-attachment bridge contract : the
 * composer's document attach door forwards exactly one call — core's
 * upload door — and never judges format, size or the inline verdict by
 * itself.
 * <p>Asserted surface: ①the H1 project guard runs before any core call, so
 * a non-member is refused with the guard's own sentence and zero bytes are
 * forwarded; ②the view mirrors core's verdict verbatim including the
 * oversized flag (the composer's detour card keys off it — swallowing the
 * flag would silently inline over-budget text); ③the door carries the
 * catalog entry permission perm:aichat:use and binds the CHAT_DOC channel
 * (signature drift = red first, upload census gate companion).
 */
class AiChatDocBridgeTest {

    private final CoreChatDocClient client = mock(CoreChatDocClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final AiChatDocController controller = new AiChatDocController(client, guard);

    @AfterEach
    void clearUser() {
        BridgeLoginSessions.release();
    }

    private void login(long userId) {
        BridgeLoginSessions.bind(userId, "TESTER");
    }

    @Test
    void uploadForwardsBytesAndMirrorsCoreVerdictIncludingOversizedFlag()
            throws IOException {
        login(7L);
        MultipartFile file = mock(MultipartFile.class);
        when(file.getOriginalFilename()).thenReturn("支付模块需求.docx");
        when(file.getContentType()).thenReturn(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        when(file.getBytes()).thenReturn(new byte[] {1, 2, 3});
        when(client.uploadChatDoc(eq(3L), eq("支付模块需求.docx"),
                eq("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
                any(byte[].class)))
                .thenReturn(new ChatDocView("3/chat-doc/202611/ab12cd34-pay.docx",
                        "支付模块需求.docx", "docx", 12345, true));

        ChatDocView out = controller.upload(3L, file).getData();

        assertEquals("3/chat-doc/202611/ab12cd34-pay.docx", out.objectKey());
        assertEquals("docx", out.fileType());
        assertEquals(12345, out.textChars());
        assertTrue(out.oversized(), "oversized verdict must survive the bridge");
        verify(guard).assertCanView(any(CurrentUser.class), eq(3L));
    }

    @Test
    void nonMemberIsRefusedByTheGuardBeforeAnyCoreFetch() {
        login(9L);
        doThrow(new ServiceException("无权访问该项目", BizErrorCode.FORBIDDEN))
                .when(guard).assertCanView(any(CurrentUser.class), eq(4L));
        MultipartFile file = mock(MultipartFile.class);

        assertThrows(ServiceException.class, () -> controller.upload(4L, file));
        verifyNoInteractions(client);
    }

    @Test
    void doorCarriesCatalogPermissionAndChatDocChannelBinding() throws NoSuchMethodException {
        Method upload = AiChatDocController.class
                .getMethod("upload", long.class, MultipartFile.class);
        RequirePermission permission = upload.getAnnotation(RequirePermission.class);
        assertEquals("perm:aichat:use", permission.value());
        Upload binding = upload.getAnnotation(Upload.class);
        assertEquals(UploadChannel.CHAT_DOC, binding.value());
    }
}
