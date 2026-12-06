package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.api.dto.ReferenceConfirmationForm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Card-side edits of auto-assembled references on a pending case draft.
 * A revocation flips the entry flag and restores the plain token while the
 * canonical form still occurs exactly once; a confirmation replaces every
 * occurrence of the candidate token with the chosen canonical form, files a
 * revocable autoRefs entry and consumes the candidate. Ghost ids and choices
 * outside the server snapshot refuse closed (the write set is not applied).
 * An empty replay writes nothing.
 */
class DraftReferenceEditsTest {

    private static final String CASE_PAYLOAD =
            "{\"title\":\"c\",\"steps\":["
                    + "{\"description\":\"open with {{ENV:timeout}} and load pool\","
                    + "\"autoRefs\":[{\"id\":\"h1\",\"family\":\"ENV\",\"key\":\"timeout\","
                    + "\"token\":\"timeout\",\"canonical\":\"{{ENV:timeout}}\",\"revoked\":false}]},"
                    + "{\"description\":\"read pool rows\",\"autoRefs\":[]}"
                    + "],\"refCandidates\":[{\"token\":\"pool\","
                    + "\"proposals\":[\"{{DATA:poolA}}\",\"{{DATA:poolB}}\"]}]}";

    private DraftConfirmationServiceFixture fixture;

    @BeforeEach
    void wireFixture() {
        fixture = new DraftConfirmationServiceFixture();
        when(fixture.named.update(anyString(), any(MapSqlParameterSource.class)))
                .thenReturn(1);
    }

    private void givenPendingCard(String payloadJson) {
        givenCard(payloadJson, 1);
    }

    private void givenCard(String payloadJson, int status) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", 900L);
        row.put("session_id", 5L);
        row.put("message_id", 12L);
        row.put("project_id", null);
        row.put("object_type", "CASE_WRITE");
        row.put("target_id", 0L);
        row.put("base_version", 0);
        row.put("schema_version", 1);
        row.put("payload_json", payloadJson);
        row.put("status", status);
        when(fixture.jdbcTemplate.queryForMap(anyString(), any())).thenReturn(row);
    }

    private JsonNode savedPayload() throws Exception {
        ObjectMapper reader = new ObjectMapper();
        ArgumentCaptor<MapSqlParameterSource> captor =
                ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(fixture.named).update(anyString(), captor.capture());
        return reader.readTree(String.valueOf(captor.getValue().getValue("payload")));
    }

    @Test
    void revocationFlipsFlagAndRestoresPlainToken() throws Exception {
        givenPendingCard(CASE_PAYLOAD);
        int changed = fixture.service.updateReferenceEdits(9L, 900L, List.of("h1"), List.of());
        assertEquals(1, changed);
        JsonNode saved = savedPayload();
        JsonNode entry = saved.path("steps").get(0).path("autoRefs").get(0);
        assertTrue(entry.path("revoked").asBoolean());
        assertEquals("open with timeout and load pool",
                saved.path("steps").get(0).path("description").asText());
    }

    @Test
    void confirmationReplacesTokenAndFilesRevocableEntry() throws Exception {
        givenPendingCard(CASE_PAYLOAD);
        int changed = fixture.service.updateReferenceEdits(9L, 900L, List.of(),
                List.of(new ReferenceConfirmationForm("pool", "{{DATA:poolB}}")));
        assertEquals(2, changed);
        JsonNode saved = savedPayload();
        JsonNode first = saved.path("steps").get(0);
        assertEquals("open with {{ENV:timeout}} and load {{DATA:poolB}}",
                first.path("description").asText());
        JsonNode added = first.path("autoRefs").get(1);
        assertEquals("DATA", added.path("family").asText());
        assertEquals("poolB", added.path("key").asText());
        assertEquals("pool", added.path("token").asText());
        assertFalse(added.path("revoked").asBoolean());
        JsonNode second = saved.path("steps").get(1);
        assertEquals("read {{DATA:poolB}} rows", second.path("description").asText());
        assertEquals(1, second.path("autoRefs").size());
        assertTrue(saved.path("refCandidates").isEmpty());
    }

    @Test
    void revocationReplayWritesNothingNew() {
        String applied = "{\"title\":\"c\",\"steps\":[{"
                + "\"description\":\"open with timeout and load pool\","
                + "\"autoRefs\":[{\"id\":\"h1\",\"family\":\"ENV\",\"key\":\"timeout\","
                + "\"token\":\"timeout\",\"canonical\":\"{{ENV:timeout}}\",\"revoked\":true}]}]}";
        givenPendingCard(applied);
        int changed = fixture.service.updateReferenceEdits(9L, 900L, List.of("h1"), List.of());
        assertEquals(0, changed);
        verify(fixture.named, never()).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void ghostRevocationIdRefusesClosed() {
        givenPendingCard(CASE_PAYLOAD);
        ServiceException error = assertThrows(ServiceException.class,
                () -> fixture.service.updateReferenceEdits(9L, 900L, List.of("h9"), List.of()));
        assertTrue(error.getMessage().contains("h9"), error.getMessage());
        verify(fixture.named, never()).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void confirmationOutsideSnapshotProposalsRefuses() {
        givenPendingCard(CASE_PAYLOAD);
        ServiceException error = assertThrows(ServiceException.class,
                () -> fixture.service.updateReferenceEdits(9L, 900L, List.of(),
                        List.of(new ReferenceConfirmationForm("pool", "{{DATA:poolZ}}"))));
        assertTrue(error.getMessage().contains("pool"), error.getMessage());
        verify(fixture.named, never()).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void appliedDraftRefusesTheEdit() {
        givenCard(CASE_PAYLOAD, 2);
        ServiceException error = assertThrows(ServiceException.class,
                () -> fixture.service.updateReferenceEdits(9L, 900L, List.of("h1"), List.of()),
                "a non-pending draft must refuse reference edits");
        assertTrue(error.getMessage().contains("already applied"), error.getMessage());
    }

    @Test
    void emptyEditsAreIdempotentNoOps() {
        givenPendingCard(CASE_PAYLOAD);
        assertEquals(0, fixture.service.updateReferenceEdits(9L, 900L, List.of(), List.of()));
        verify(fixture.named, never()).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void doubleOccurrenceKeepsCanonicalTextButStillFlagsRevoked() throws Exception {
        String doubled = "{\"title\":\"c\",\"steps\":[{"
                + "\"description\":\"{{ENV:timeout}} then {{ENV:timeout}}\","
                + "\"autoRefs\":[{\"id\":\"h1\",\"family\":\"ENV\",\"key\":\"timeout\","
                + "\"token\":\"timeout\",\"canonical\":\"{{ENV:timeout}}\",\"revoked\":false}]}]}";
        givenPendingCard(doubled);
        int changed = fixture.service.updateReferenceEdits(9L, 900L, List.of("h1"), List.of());
        assertEquals(1, changed);
        JsonNode saved = savedPayload();
        JsonNode step = saved.path("steps").get(0);
        assertTrue(step.path("autoRefs").get(0).path("revoked").asBoolean());
        assertEquals("{{ENV:timeout}} then {{ENV:timeout}}",
                step.path("description").asText());
    }

    @Test
    void cardWithoutStepArrayRefusesClosed() {
        givenPendingCard("{\"stagingToken\":\"tok-1\"}");
        ServiceException error = assertThrows(ServiceException.class,
                () -> fixture.service.updateReferenceEdits(9L, 900L, List.of("h1"), List.of()));
        assertTrue(error.getMessage().contains("references"), error.getMessage());
        verify(fixture.named, never()).update(anyString(), any(MapSqlParameterSource.class));
    }

    @Test
    void alreadyConsumedCandidateIsSkippedIdempotently() {
        String consumed = "{\"title\":\"c\",\"steps\":[{"
                + "\"description\":\"load {{DATA:poolB}}\",\"autoRefs\":[{"
                + "\"id\":\"confirm-pool\",\"family\":\"DATA\",\"key\":\"poolB\","
                + "\"token\":\"pool\",\"canonical\":\"{{DATA:poolB}}\",\"revoked\":false}]}]}";
        givenPendingCard(consumed);
        int changed = fixture.service.updateReferenceEdits(9L, 900L, List.of(),
                List.of(new ReferenceConfirmationForm("pool", "{{DATA:poolB}}")));
        assertEquals(0, changed);
        verify(fixture.named, never()).update(anyString(), any(MapSqlParameterSource.class));
    }
}
