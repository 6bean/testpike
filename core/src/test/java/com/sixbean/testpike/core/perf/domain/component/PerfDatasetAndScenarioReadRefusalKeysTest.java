package com.sixbean.testpike.core.perf.domain.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.executor.domain.component.ArtifactStorage;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Dataset loading and scenario snapshot refusals must carry the stable message
 * key so the workbench renders them in the reader's language; the backend
 * sentence stays the fallback for older clients.
 */
class PerfDatasetAndScenarioReadRefusalKeysTest {

    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final ArtifactStorage storage = mock(ArtifactStorage.class);
    private final PerfDatasetRows rows =
            new PerfDatasetRows(jdbc, storage, mock(PerfCsvParser.class), new ObjectMapper());

    @Test
    void unknownDatasetCarriesStableKeyAndTheDatasetId() {
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class)))
                .thenReturn(java.util.Collections.<Map<String, Object>>emptyList());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> rows.load(7L, 42L));

        assertEquals("perf.dataset.not_found", refusal.getMessageKey());
        assertArrayEquals(new Object[]{42L}, refusal.getParams());
    }

    @Test
    void missingDatasetObjectCarriesStableKeyAndTheDatasetId() {
        when(jdbc.queryForList(anyString(), any(SqlParameterSource.class)))
                .thenReturn(List.of(Map.of("object_key", "perf/datasets/42.csv")));
        when(storage.readBytesQuietly(anyString())).thenReturn(null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> rows.load(7L, 42L));

        assertEquals("perf.dataset.file_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{42L}, refusal.getParams());
    }

    @Test
    void rowSerializationFailureCarriesStableKey() throws JsonProcessingException {
        ObjectMapper brokenMapper = mock(ObjectMapper.class);
        when(brokenMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("boom") { });
        PerfDatasetRows.Dataset dataset =
                new PerfDatasetRows.Dataset(42L, List.of("user"), List.of(List.of("alice")));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> dataset.toJsonRows(brokenMapper));

        assertEquals("perf.dataset.row_serialize_failed", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void corruptScenarioJsonCarriesStableKeyAndTheSceneName() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> PerfScenarioReadSupport.readJson(new ObjectMapper(), "{broken", "steps"));

        assertEquals("perf.read.json_parse_failed", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"steps"}, refusal.getParams());
    }

    @Test
    void unsupportedSharedSessionStrategyCarriesStableKeyAndBothFragments() {
        String engineRefusal = " cannot carry a shared login session";
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> PerfScenarioReadSupport.rejectSharedSessionStrategy(
                        Map.of("login_strategy", "SHARED"), engineRefusal));

        assertEquals("perf.read.login_strategy_rejected", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"SHARED", engineRefusal}, refusal.getParams());
    }
}
