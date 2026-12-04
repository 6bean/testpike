package com.sixbean.testpike.core.apitest.api.controller;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunEventsPage;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetDetail;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunEventTrail;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunSetService;
import com.sixbean.testpike.core.events.api.dto.TaskEventRow;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Contract of the whole-collection run tail read door: one run set is anchored
 * through the shared process-event window reader (kind + three-key anchor
 * single source on {@link ApiRunEventTrail}), and an unknown set refuses
 * before the ledger is touched so the viewer gets the ordinary not-found
 * answer instead of a silent empty window.
 */
class ApiRunSetInternalControllerTest {

    private final ApiRunSetService runSetService = mock(ApiRunSetService.class);
    private final TaskEventWindowReader events = mock(TaskEventWindowReader.class);
    private final ApiRunSetInternalController controller =
            new ApiRunSetInternalController(runSetService, events);

    @Test
    void tailWindowServesTheRunSetStreamThroughTheSharedDoor() {
        TaskEventRow row = new TaskEventRow(9L, "step", "已关闭整集运行 #77", "共 3 跳",
                "2026-12-01T01:00:00");
        when(events.since(ApiRunEventTrail.JOB_KIND, "77", "77", 5L, 20))
                .thenReturn(List.of(row));

        ApiRunEventsPage page = controller.processEvents(77L, 5L, 20).getData();

        assertEquals(List.of(row), page.events());
        verify(runSetService).detail(77L);
    }

    @Test
    void unknownRunSetRefusesBeforeTheLedgerIsRead() {
        when(runSetService.detail(99L)).thenThrow(new ServiceException("run set 99 does not exist"));

        assertThrows(ServiceException.class, () -> controller.processEvents(99L, 0L, null));

        verify(events, never()).since(any(), any(), any(), anyLong(), any());
    }
}
