package com.sixbean.testpike.core.apiaccess.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionService;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessWriteResult;
import com.sixbean.testpike.core.apiaccess.domain.service.ApiAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Every refusal this landing strategy raises must carry the stable message key
 * plus the positional values the localized sentence interpolates, so the
 * confirmation card can render the sentence in the reader's language while the
 * Chinese text stays the fallback.
 */
class ApiAccessWriteDraftStrategyRefusalTest {

    private static final long OPERATOR = 1001L;
    private static final long SESSION = 2002L;
    private static final long PROJECT = 3003L;
    private static final long DRAFT = 4004L;

    private final ChatSessionService sessionService = mock(ChatSessionService.class);
    private final ApiAccessService apiAccessService = mock(ApiAccessService.class);
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final ApiAccessWriteDraftStrategy strategy =
            new ApiAccessWriteDraftStrategy(apiAccessService, sessionService, jdbcTemplate);

    private void givenSession() {
        when(sessionService.findById(SESSION)).thenReturn(
                new ChatSessionInfo(SESSION, PROJECT, OPERATOR, "title", 2, "{}", 1, 0L, 0L));
    }

    private Map<String, Object> draft(String payloadJson) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", DRAFT);
        row.put("session_id", SESSION);
        row.put("payload_json", payloadJson);
        return row;
    }

    @Test
    void missingEndpointKeyCarriesStableKey() {
        givenSession();

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> strategy.land(draft("{\"arguments\":{}}"), OPERATOR));

        assertEquals("apiaccess.write_draft.endpoint_missing", refusal.getMessageKey());
    }

    @Test
    void unparsablePayloadCarriesStableKey() {
        givenSession();

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> strategy.land(draft("not-json"), OPERATOR));

        assertEquals("apiaccess.write_draft.payload_invalid", refusal.getMessageKey());
    }

    @Test
    void landingRefusalCarriesStableKeyWithReason() {
        givenSession();
        when(apiAccessService.landConfirmedChange(anyLong(), anyLong(), any())).thenReturn(
                new ApiAccessWriteResult("demo.endpoint", false, "write switch is off", 403, null, null, 5L));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> strategy.land(draft("{\"endpointKey\":\"demo.endpoint\"}"), OPERATOR));

        assertEquals("apiaccess.write_draft.landing_refused", refusal.getMessageKey());
        assertEquals(1, refusal.getParams().length);
        assertEquals("write switch is off", refusal.getParams()[0]);
    }
}
