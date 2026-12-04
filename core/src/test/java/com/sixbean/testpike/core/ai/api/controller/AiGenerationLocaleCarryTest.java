package com.sixbean.testpike.core.ai.api.controller;

import com.sixbean.testpike.common.config.LocaleThreadScope;
import com.sixbean.testpike.common.mq.AiGenMessage;
import com.sixbean.testpike.core.ai.api.dto.AiTaskCreateInput;
import com.sixbean.testpike.core.ai.api.dto.AiTaskInfo;
import com.sixbean.testpike.core.ai.domain.service.AiTaskService;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Producer-side locale carry for the generation doors
 * The internal create and retry doors stamp the current thread's UI
 * locale onto the published message, so a generation started from an English
 * session produces English-facing prose even though ai-service runs on a
 * pooled listener thread with no HTTP header of its own.
 */
class AiGenerationLocaleCarryTest {

    private final AiTaskService aiTaskService = mock(AiTaskService.class);
    private final AiGenPublisher aiGenPublisher = mock(AiGenPublisher.class);
    private final AiTaskInternalController controller =
            new AiTaskInternalController(aiTaskService, aiGenPublisher, null);

    @Test
    void createPublishesTheMessageWithTheThreadLocale() {
        when(aiTaskService.create(any(AiTaskCreateInput.class))).thenReturn(11L);
        AiTaskCreateInput input = new AiTaskCreateInput(2L, 3L, 1, "req", null, null, null);
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("en-US")) {
            controller.create(input, null);
        }
        ArgumentCaptor<AiGenMessage> captor = ArgumentCaptor.forClass(AiGenMessage.class);
        verify(aiGenPublisher).publish(captor.capture());
        assertEquals("en-US", captor.getValue().locale());
        assertEquals(11L, captor.getValue().taskId());
    }

    @Test
    void retryRepublishesWithTheFreshThreadLocale() {
        AiTaskInfo task = new AiTaskInfo(9L, 7L, 5L, 1, 1, "找回单任务", null, null,
                null, null, null, 2, null, null, null, null);
        when(aiTaskService.get(9L)).thenReturn(task);
        try (LocaleThreadScope ignored = LocaleThreadScope.bind("en-US")) {
            controller.retry(9L);
        }
        ArgumentCaptor<AiGenMessage> captor = ArgumentCaptor.forClass(AiGenMessage.class);
        verify(aiGenPublisher).publish(captor.capture());
        assertEquals("en-US", captor.getValue().locale());
        assertEquals(2, captor.getValue().genSeq(), "retry still rides the fresh genSeq");
    }

    @Test
    void noRequestLocalePublishesTheChineseDefaultTrack() {
        when(aiTaskService.create(any(AiTaskCreateInput.class))).thenReturn(12L);
        AiTaskCreateInput input = new AiTaskCreateInput(2L, 3L, 1, "req", null, null, null);
        try (LocaleThreadScope ignored = LocaleThreadScope.bind(null)) {
            controller.create(input, null);
        }
        ArgumentCaptor<AiGenMessage> captor = ArgumentCaptor.forClass(AiGenMessage.class);
        verify(aiGenPublisher).publish(captor.capture());
        assertEquals("zh-CN", captor.getValue().locale());
    }
}
