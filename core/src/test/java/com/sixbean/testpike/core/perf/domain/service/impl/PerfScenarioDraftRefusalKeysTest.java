package com.sixbean.testpike.core.perf.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.perf.api.dto.PerfScenarioDraftRequest;
import com.sixbean.testpike.core.perf.domain.component.PerfAiSwitchGate;
import com.sixbean.testpike.core.perf.domain.component.PerfStepActionGate;
import com.sixbean.testpike.core.perf.infrastructure.remote.client.AiServicePerfDraftClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * Scenario-draft refusals must carry the stable message key so the wizard can
 * render them in the reader's language while the backend sentence stays the
 * fallback for older clients.
 */
class PerfScenarioDraftRefusalKeysTest {

    private final PerfScenarioDraftServiceImpl service = new PerfScenarioDraftServiceImpl(
            mock(PerfAiSwitchGate.class),
            mock(AiServicePerfDraftClient.class),
            mock(PerfStepActionGate.class),
            new ObjectMapper());

    @Test
    void missingProjectCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.draft(new PerfScenarioDraftRequest(null, "verify checkout under load")));

        assertEquals("perf.draft.projectRequired", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void blankIntentCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.draft(new PerfScenarioDraftRequest(11L, "   ")));

        assertEquals("perf.draft.intentRequired", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }
}
