package com.sixbean.testpike.core.explore.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineInfo;
import com.sixbean.testpike.core.appauto.domain.component.AppautoMatrixDeviceResolver;
import com.sixbean.testpike.core.credential.domain.component.CredPlaceholderInjector;
import com.sixbean.testpike.core.executor.domain.component.AppAutoDispatchSupport;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Mobile exploration envelope refusals must carry the stable message key plus
 * the values the localized sentence interpolates, so the run dialog can render
 * the refusal in the reader's language while the backend sentence stays the
 * fallback.
 */
class AppautoExploreEnvelopeRefusalTest {

    private static final long PROJECT = 3101L;
    private static final long SESSION = 8802L;
    private static final String ENGINE_NAME = "Appium Android engine";

    private final AppAutoDispatchSupport dispatchSupport = mock(AppAutoDispatchSupport.class);
    private final AppautoMatrixDeviceResolver deviceResolver = mock(AppautoMatrixDeviceResolver.class);
    private final CredPlaceholderInjector credInjector = mock(CredPlaceholderInjector.class);
    private final ObjectMapper objectMapper = mock(ObjectMapper.class);
    private final AppautoExploreEnvelopeEnricher enricher = new AppautoExploreEnvelopeEnricher(
            dispatchSupport, deviceResolver, credInjector, objectMapper);

    private final AppautoEngineInfo engine = new AppautoEngineInfo(1L, "appium", ENGINE_NAME,
            List.of(), List.of("android"), 1, "python", Map.of(), Map.of(), List.of(),
            List.of(), Map.of(), 1, null, null, null, null);

    private void stubMobileEnvelope() {
        when(dispatchSupport.parseEnvelopeTolerant(anyString()))
                .thenReturn(new HashMap<>(Map.of("kind", "explore-act", "target", "mobile")));
        when(dispatchSupport.resolveDefaultEngine()).thenReturn(engine);
        when(dispatchSupport.engineProjection(engine)).thenReturn(Map.of());
    }

    @Test
    void absentDeviceCarriesStableKeyWithEngineName() {
        stubMobileEnvelope();
        when(deviceResolver.resolve(anyLong(), anyString(), anyInt())).thenReturn(null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> enricher.enrich(PROJECT, "{}", null, SESSION));

        assertEquals("explore.envelope.no_device", refusal.getMessageKey());
        assertArrayEquals(new Object[]{ENGINE_NAME}, refusal.getParams());
    }

    @Test
    void unbuildableEnvelopeCarriesStableKeyWithProjectSessionAndCause() {
        stubMobileEnvelope();
        when(deviceResolver.resolve(anyLong(), anyString(), anyInt()))
                .thenReturn(Map.of("deviceKind", "android"));
        when(credInjector.inject(anyLong(), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        try {
            when(objectMapper.writeValueAsString(any()))
                    .thenThrow(new IllegalStateException("boom"));
        } catch (Exception impossible) {
            throw new AssertionError(impossible);
        }

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> enricher.enrich(PROJECT, "{}", null, SESSION));

        assertEquals("explore.envelope.serialize_failed", refusal.getMessageKey());
        assertArrayEquals(new Object[]{PROJECT, SESSION, "IllegalStateException"},
                refusal.getParams());
    }
}
