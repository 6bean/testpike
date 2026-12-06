package com.sixbean.testpike.admin.apitest.api.controller;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guidance contract for flow-template instantiation: the missing-target error
 * must name the exact request field and where the caller selects the target
 * collection. The validation branch runs before any collaborator is touched,
 * so the controller stands with null clients here (L2 unit scope only; the
 * cross-service chain is covered by L3 apitest journeys).
 */
class FlowTemplateInstantiateTest {

    private final FlowTemplateController controller =
            new FlowTemplateController(null, null, null);

    @Test
    void 实例化_请求体缺目标集合_拒件点名参数与选择入口() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.instantiate(1L, Map.of()));
        assertEquals(40001, ex.getCode());
        assertTrue(ex.getMessage().contains("targetCollectionId"),
                () -> "须点名缺失的请求字段: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("API Testing"),
                () -> "须点名选择目标集合的页面入口: " + ex.getMessage());
    }

    @Test
    void 实例化_空请求体_同拒件不空转() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.instantiate(1L, null));
        assertEquals(40001, ex.getCode());
        assertTrue(ex.getMessage().contains("targetCollectionId"),
                () -> "空请求体同样点名缺失字段: " + ex.getMessage());
    }
}
