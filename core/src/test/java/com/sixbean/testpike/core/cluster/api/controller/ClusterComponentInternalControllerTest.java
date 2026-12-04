package com.sixbean.testpike.core.cluster.api.controller;

import com.sixbean.testpike.core.cluster.api.dto.ClusterComponentInfo;
import com.sixbean.testpike.core.cluster.domain.service.ClusterComponentService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


class ClusterComponentInternalControllerTest {

    private final ClusterComponentService service = mock(ClusterComponentService.class);
    private final ClusterComponentInternalController controller =
            new ClusterComponentInternalController(service);

    @Test
    void 台账全量_十字段原样透出_三色与理由不加工() {
        LocalDateTime now = LocalDateTime.now();
        when(service.listAll()).thenReturn(List.of(
                new ClusterComponentInfo(1L, "node-a", "engine-runtime", "1.2.3", "1.2.3",
                        ">=1.0", "GREEN", "caught up with the baseline", "heartbeat", now, "https://appium.io", null, null),
                new ClusterComponentInfo(2L, "node-b", "executor", null, "0.9.0",
                        ">=0.8", "UNKNOWN", "node has not reported a version yet (grey: no evidence, never guess green)", "scan", now, null, null, null)));
        List<ClusterComponentInfo> got = controller.list().getData();
        assertEquals(2, got.size());
        ClusterComponentInfo green = got.get(0);
        assertEquals("node-a", green.nodeId());
        assertEquals("GREEN", green.supportState());
        assertEquals("caught up with the baseline", green.stateReason());
        assertEquals("heartbeat", green.source());
        assertEquals(now, green.reportedAt());
        ClusterComponentInfo grey = got.get(1);
        assertEquals("UNKNOWN", grey.supportState());
        assertEquals("node has not reported a version yet (grey: no evidence, never guess green)", grey.stateReason());
        verify(service).listAll();
    }

    @Test
    void 台账空_空集合非null() {
        when(service.listAll()).thenReturn(List.of());
        List<ClusterComponentInfo> got = controller.list().getData();
        assertEquals(0, got.size());
    }

    @Test
    void 服务异常_原样上抛不吞() {
        when(service.listAll()).thenThrow(new IllegalStateException("库连不上"));
        assertThrows(IllegalStateException.class, () -> controller.list());
    }
}
