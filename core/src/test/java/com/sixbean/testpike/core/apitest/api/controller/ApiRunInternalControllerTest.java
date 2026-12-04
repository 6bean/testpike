package com.sixbean.testpike.core.apitest.api.controller;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunEventsPage;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunEventTrail;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunService;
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
 * Contract of the API-test run tail read door: one run is anchored through
 * the shared process-event window reader (kind + anchor single source on
 * {@link ApiRunEventTrail}), and an unknown run refuses before the ledger is
 * touched so the viewer gets the ordinary not-found answer instead of a
 * silent empty window.
 */
class ApiRunInternalControllerTest {

    private final ApiRunService runService = mock(ApiRunService.class);
    private final TaskEventWindowReader events = mock(TaskEventWindowReader.class);
    private final ApiRunInternalController controller =
            new ApiRunInternalController(runService, events);

    @Test
    void tailWindowServesTheRunStreamThroughTheSharedDoor() {
        TaskEventRow row = new TaskEventRow(8L, "step", "已提交运行 #42", "已提交到执行器",
                "2026-12-01T01:00:00");
        when(events.since(ApiRunEventTrail.JOB_KIND, "42", "42", 7L, 50))
                .thenReturn(List.of(row));

        ApiRunEventsPage page = controller.processEvents(42L, 7L, 50).getData();

        assertEquals(List.of(row), page.events());
    }

    @Test
    void unknownRunRefusesBeforeTheLedgerIsRead() {
        when(runService.get(99L)).thenThrow(new ServiceException("run 99 does not exist"));

        assertThrows(ServiceException.class, () -> controller.processEvents(99L, 0L, null));

        verify(events, never()).since(any(), any(), any(), anyLong(), any());
    }
}
