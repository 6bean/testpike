package com.sixbean.testpike.admin.mock.api.controller;

import com.sixbean.testpike.admin.mock.infrastructure.remote.client.CoreMockRuleClient;
import com.sixbean.testpike.admin.mock.infrastructure.remote.client.RestMockServerLoadClient;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * R63 refusal-guidance contract for the mock admin door: a blank recording
 * target and an unreachable traffic-plane health port must both name where
 * the user fixes the problem next. Remote clients are stubbed only to reach
 * the wording under test.
 */
class MockAdminDoorRefusalGuidanceTest {

    @Test
    void blankRecordingTargetRefusalNamesTheDialogAndField() {
        MockRecordingController controller =
                new MockRecordingController(mock(CoreMockRuleClient.class));
        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.start(1L, null));
        assertTrue(refused.getMessage().contains("\""),
                "repair entry label must be quoted: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("enter"),
                "action word missing: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("base URL"),
                "must name the field label: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("Recording Replay"),
                "must name the page: " + refused.getMessage());
    }

    @Test
    void unreachableManagementPortRefusalNamesTheConfigKey() {
        RestMockServerLoadClient client =
                new RestMockServerLoadClient("http://127.0.0.1:9/load");
        ServiceException refused = assertThrows(ServiceException.class, client::loadState);
        assertTrue(refused.getMessage().contains("http://127.0.0.1:9/load"),
                "must echo the unreachable management url: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("check"),
                "action word missing: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("mockserver.management-url"),
                "must name the configuration key: " + refused.getMessage());
    }
}
