package com.sixbean.testpike.core.mock.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.MockRecordingFrameBatchMessage;
import com.sixbean.testpike.common.mq.MockRecordingFrameMessage;
import com.sixbean.testpike.core.mock.api.controller.MockAiJobInternalController;
import com.sixbean.testpike.core.mock.api.dto.MockAiJobStatusUpdate;
import com.sixbean.testpike.core.mock.domain.component.MockBodyTruncator;
import com.sixbean.testpike.core.mock.domain.component.MockRecordingFrameStore;
import com.sixbean.testpike.core.mock.domain.component.MockoonDialectRenderer;
import com.sixbean.testpike.core.mock.domain.component.WireMockDialectRenderer;
import com.sixbean.testpike.core.mock.domain.service.MockAiJobService;
import com.sixbean.testpike.core.mock.domain.service.MockSpaceService;
import com.sixbean.testpike.core.mock.domain.service.MockStubService;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.support.RefusalGuidanceAssertions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * R63 refusal-guidance contract for the mock simulation domain: every
 * on-screen refusal must echo the offending value, quote the reachable entry
 * with its on-screen label and carry a next-action sentence. Infrastructure
 * (jdbc/config) is mocked only to isolate the wording under test — no
 * business call path is faked.
 */
class MockRefusalGuidanceTest {

    @Test
    void ghostSpaceHitLedgerRefusalNamesTheIdAndTheInspectorEntry() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class),
                eq(Integer.class))).thenReturn(0);
        MockHitQueryServiceImpl service = new MockHitQueryServiceImpl(jdbc, new ObjectMapper());
        ServiceException refused = assertThrows(ServiceException.class,
                () -> service.listBySpace(9001L, null, 1, 20));
        RefusalGuidanceAssertions.assertThreeElements(refused.getMessage(), "9001");
        assertTrue(refused.getMessage().contains("Traffic Inspector"),
                "must name the inspector tab: " + refused.getMessage());
    }

    @Test
    void unknownStatusWritebackRefusalShowsAllowedValuesAndAnExample() {
        MockAiJobInternalController controller = new MockAiJobInternalController(
                mock(MockAiJobService.class), mock(MockSpaceService.class),
                mock(AiGenPublisher.class),
                mock(com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader.class));
        ServiceException refused = assertThrows(ServiceException.class,
                () -> controller.updateStatus(1L, new MockAiJobStatusUpdate("paused", null, null)));
        assertTrue(refused.getMessage().contains("paused"),
                "must echo the submitted value: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("running"),
                "must list allowed targets: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("example shape"),
                "must show the correct form: " + refused.getMessage());
    }

    @Test
    void unknownDialectRefusalShowsBothFormatsAndAnExample() {
        MockDialectExportServiceImpl service = new MockDialectExportServiceImpl(
                mock(MockSpaceService.class), mock(MockStubService.class),
                mock(MockoonDialectRenderer.class), mock(WireMockDialectRenderer.class));
        ServiceException refused = assertThrows(ServiceException.class,
                () -> service.export(1L, "postman"));
        assertTrue(refused.getMessage().contains("postman"),
                "must echo the submitted dialect: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("re-export"),
                "must carry a next-action sentence: " + refused.getMessage());
        assertTrue(refused.getMessage().contains("format=wiremock"),
                "must show the correct form: " + refused.getMessage());
    }

    @Test
    void missingBoxFrameRefusalPointsToTheOpenBoxButton() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class), eq(String.class)))
                .thenReturn(List.of());
        MockRecordingFrameServiceImpl service = frameService(jdbc);
        ServiceException refused = assertThrows(ServiceException.class,
                () -> service.consumeBatch(frameBatch(77L)));
        RefusalGuidanceAssertions.assertThreeElements(refused.getMessage(), "77");
        assertTrue(refused.getMessage().contains("Open Box"),
                "must name the open-box button: " + refused.getMessage());
    }

    @Test
    void sealedBoxFrameRefusalPointsToAFreshBox() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class), eq(String.class)))
                .thenReturn(List.of("stopped"));
        MockRecordingFrameServiceImpl service = frameService(jdbc);
        ServiceException refused = assertThrows(ServiceException.class,
                () -> service.consumeBatch(frameBatch(77L)));
        RefusalGuidanceAssertions.assertThreeElements(refused.getMessage(), "77");
        assertTrue(refused.getMessage().contains("sealed"),
                "must state the box outcome: " + refused.getMessage());
    }

    private MockRecordingFrameServiceImpl frameService(NamedParameterJdbcTemplate jdbc) {
        MockBodyTruncator truncator = mock(MockBodyTruncator.class);
        when(truncator.cap(any())).thenAnswer(inv -> inv.getArgument(0));
        return new MockRecordingFrameServiceImpl(jdbc, mock(MockRecordingFrameStore.class),
                truncator, new ObjectMapper());
    }

    private MockRecordingFrameBatchMessage frameBatch(long recordingId) {
        MockRecordingFrameMessage frame = new MockRecordingFrameMessage("f-1", "GET", "/api/ping",
                Map.of(), null, 200, Map.of(), "ok", 5, 1L, "space-key", recordingId);
        return new MockRecordingFrameBatchMessage("b-1", List.of(frame), 1L);
    }
}
