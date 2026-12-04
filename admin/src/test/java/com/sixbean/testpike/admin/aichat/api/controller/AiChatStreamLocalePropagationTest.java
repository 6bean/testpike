package com.sixbean.testpike.admin.aichat.api.controller;

import com.sixbean.testpike.admin.aichat.api.dto.ChatStreamRequest;
import com.sixbean.testpike.admin.aichat.app.component.SseWindowSettings;
import com.sixbean.testpike.admin.aichat.app.service.ChatStreamBridge;
import com.sixbean.testpike.admin.aichat.app.component.StreamFrameWriter;
import com.sixbean.testpike.admin.aichat.infrastructure.remote.client.CoreAiChatClient;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.aichat.ChatDocAttachment;
import com.sixbean.testpike.common.aichat.ChatImageAttachment;
import com.sixbean.testpike.common.aichat.ChatObjectRef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The dialog pump runs on a per-stream virtual thread, and the outbound
 * X-Locale header is stamped from the thread-bound locale holder at call
 * time — so a thread that does not inherit the request locale sends the
 * Chinese default downstream and every generated clause answers in the
 * wrong language (the R83 propagation chain breaks exactly here).
 * This contract pins the pump thread's locale to the asking request's
 * track, proving the door hands the locale over the thread boundary
 * instead of letting the pump read an unrelated default.
 */
class AiChatStreamLocalePropagationTest {

    /** Records the thread locale the pump sees when it starts. */
    private static final class LocaleRecordingBridge extends ChatStreamBridge {
        private final CountDownLatch pumped = new CountDownLatch(1);
        private volatile Locale pumpedLocale;

        private LocaleRecordingBridge() {
            super((CoreAiChatClient) null);
        }

        @Override
        public void stream(long sessionId, long userId, String prompt,
                           List<ChatObjectRef> refObjects,
                           List<ChatImageAttachment> attachments, Long resumeCursor,
                           StreamFrameWriter writer,
                           boolean systemManager,
                           String questionContext, List<ChatDocAttachment> docAttachments) {
            pumpedLocale = LocaleContextHolder.getLocale();
            pumped.countDown();
        }
    }

    @AfterEach
    void restoreThreadContext() {
        LocaleContextHolder.resetLocaleContext();
        UserContext.clear();
    }

    @Test
    void pumpThreadSeesTheAskingRequestsLocaleTrack() throws Exception {
        // Pick the track that differs from the JVM default so an
        // unpropagated pump thread can never pass by coincidence.
        Locale asking = "en".equalsIgnoreCase(Locale.getDefault().getLanguage())
                ? Locale.SIMPLIFIED_CHINESE
                : Locale.US;
        LocaleContextHolder.setLocale(asking);
        UserContext.set(new CurrentUser(7L, "locale-probe", "probe", "qa", List.of(), 0L, null));

        LocaleRecordingBridge bridge = new LocaleRecordingBridge();
        ProjectAccessGuard guard = Mockito.mock(ProjectAccessGuard.class);
        Mockito.when(guard.isSystemManager(Mockito.any())).thenReturn(false);
        AiChatStreamController controller = new AiChatStreamController(
                bridge,
                Mockito.mock(CoreAiChatClient.class),
                guard,
                new SseWindowSettings(60_000L));

        MockHttpServletResponse response = new MockHttpServletResponse();
        SseEmitter emitter = controller.stream(42L,
                new ChatStreamRequest("answer me in my language", null, null, null, null, null),
                response);
        assertThat(emitter).isNotNull();
        assertThat(bridge.pumped.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(bridge.pumpedLocale.getLanguage())
                .as("the dialog pump must inherit the asking request's UI locale")
                .isEqualTo(asking.getLanguage());
    }
}
