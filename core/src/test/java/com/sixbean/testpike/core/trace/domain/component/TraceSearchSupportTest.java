package com.sixbean.testpike.core.trace.domain.component;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.trace.api.dto.TraceSearchHit;
import com.sixbean.testpike.core.trace.api.dto.TraceSearchInput;
import com.sixbean.testpike.core.trace.api.dto.TraceSearchResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Contract of the read-only trace search door: a matching execution snapshot
 * yields one bounded preview carrying its reference and page anchor, while a
 * scope the caller cannot see (foreign project / another account) yields zero
 * rows with an honest scope note rather than an error or a silent empty list.
 */
class TraceSearchSupportTest {

    private JdbcTemplate jdbcTemplate;
    private ConfigService configService;
    private TraceSearchSupport support;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        configService = mock(ConfigService.class);
        when(configService.getValue(anyString(), anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            return TraceSearchSupport.KEY_SCAN_ROWS.equals(key) ? "400" : "50";
        });
        support = new TraceSearchSupport(jdbcTemplate, configService);
    }

    @Test
    void matchingStepReturnsBoundedPreviewWithReferenceAndAnchor() {
        String body = "{\"url\":\"/api/login\",\"request\":{\"user\":\"tester\"},"
                + "\"response\":{\"code\":200}}";
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 9001L);
        row.put("task_id", 41L);
        row.put("step_no", 3);
        row.put("kind", "http");
        row.put("created_at", Timestamp.valueOf("2026-11-30 10:15:00"));
        row.put("request_snapshot", gzip(body));
        row.put("response_snapshot", gzip(body));
        row.put("assertions_snapshot", gzip(body));
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(row));

        TraceSearchResult result = support.search(new TraceSearchInput(
                7L, 12L, "exec", "login", null, 7, 10));

        assertEquals(1, result.hits().size());
        TraceSearchHit hit = result.hits().get(0);
        assertEquals("exec", hit.source());
        assertEquals(41L, hit.parentId());
        assertEquals("exec-task:41:step:3", hit.reference());
        assertEquals("/execution?tab=process", hit.anchor());
        assertTrue(hit.preview().length() <= TraceSearchSupport.PREVIEW_CHARS + 1,
                "preview must stay inside the character budget");
        assertTrue(hit.preview().contains("/api/login"));
        assertEquals("2026-11-30T10:15", hit.createdAt());
        assertTrue(result.note().contains("Matched 1 record"), result.note());
    }

    @Test
    void keywordMissInsideVisibleProjectReturnsEmptyHitsWithScopeNote() {
        Map<String, Object> unrelated = new LinkedHashMap<>();
        unrelated.put("id", 9002L);
        unrelated.put("task_id", 42L);
        unrelated.put("step_no", 1);
        unrelated.put("kind", "http");
        unrelated.put("created_at", Timestamp.valueOf("2026-11-30 09:00:00"));
        unrelated.put("request_snapshot", gzip("{\"url\":\"/orders\"}"));
        unrelated.put("response_snapshot", gzip("{\"code\":200}"));
        unrelated.put("assertions_snapshot", gzip("[]"));
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(unrelated));

        TraceSearchResult result = support.search(new TraceSearchInput(
                7L, 12L, "exec", "login", null, 7, 10));

        assertTrue(result.hits().isEmpty());
        assertTrue(result.note().contains("No matching process records"), result.note());
        assertTrue(result.note().contains("project 7"), result.note());
        assertTrue(result.note().contains("last 7 day"), result.note());
    }

    @Test
    void foreignScopeYieldsZeroRowsBecauseProjectAndOwnerBindIntoTheQuery() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        TraceSearchResult result = support.search(new TraceSearchInput(
                7L, 12L, "chat", "login", null, 3, 10));

        assertTrue(result.hits().isEmpty());
        assertTrue(result.note().contains("dialog process frames only"), result.note());

        ArgumentCaptor<Object[]> params = ArgumentCaptor.forClass(Object[].class);
        org.mockito.Mockito.verify(jdbcTemplate, org.mockito.Mockito.atLeastOnce())
                .queryForList(anyString(), params.capture());
        List<Object> bound = new ArrayList<>();
        for (Object[] capture : params.getAllValues()) {
            bound.addAll(List.of(capture));
        }
        assertTrue(bound.contains(7L), "project id must bind into the query, not filter after read");
        assertTrue(bound.contains(12L), "session owner must bind into the query, not filter after read");
        assertTrue(bound.contains(3), "look-back window must bind into the query");
    }

    @Test
    void longBodyIsTruncatedToThePreviewBudget() {
        String longBody = "x".repeat(1200);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 9003L);
        row.put("task_id", 43L);
        row.put("step_no", 2);
        row.put("kind", "ws");
        row.put("created_at", Timestamp.valueOf("2026-11-30 08:00:00"));
        row.put("request_snapshot", gzip(longBody));
        row.put("response_snapshot", null);
        row.put("assertions_snapshot", null);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(row));

        TraceSearchResult result = support.search(new TraceSearchInput(
                7L, 12L, "exec", null, null, 7, 10));

        assertEquals(1, result.hits().size());
        String preview = result.hits().get(0).preview();
        assertTrue(preview.startsWith("xxxx"));
        assertTrue(preview.endsWith("…"));
        assertFalse(preview.length() > TraceSearchSupport.PREVIEW_CHARS + 1);
    }

    private static byte[] gzip(String text) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(text.getBytes(StandardCharsets.UTF_8));
            gz.finish();
            return out.toByteArray();
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
    }
}
