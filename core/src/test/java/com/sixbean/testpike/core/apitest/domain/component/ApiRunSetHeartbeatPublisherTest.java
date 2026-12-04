package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The heartbeat publisher keeps a collection stream alive while a hop waits
 * on the executor: it writes at most one frame per hot interval, joins the
 * same stream anchor, and never touches a set whose last frame is still
 * fresh. The decision logic is exercised directly (the SQL round only feeds
 * the same list), so a wrong interval or an off-anchor write shows up here.
 */
class ApiRunSetHeartbeatPublisherTest {

    private static final Instant NOW = Instant.parse("2026-12-01T01:00:00Z");

    private final NamedParameterJdbcTemplate namedJdbc = mock(NamedParameterJdbcTemplate.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ConfigService config = mock(ConfigService.class);

    private ApiRunSetHeartbeatPublisher publisher() {
        when(config.getValue(eq("ui.tail.detail-max"), anyString())).thenReturn("16384");
        when(config.getValue(eq(ApiRunSetHeartbeatPublisher.HEARTBEAT_SECONDS_KEY), anyString()))
                .thenReturn("15");
        return new ApiRunSetHeartbeatPublisher(namedJdbc, config,
                new ApiRunEventTrail(new TaskEventWriter(jdbc, config)));
    }

    private static ApiRunSetHeartbeatPublisher.WaitingHop hop(long setId, int hopNo, int total,
                                                              long waitedSeconds, Instant lastFrame) {
        return new ApiRunSetHeartbeatPublisher.WaitingHop(setId, hopNo, total, waitedSeconds,
                lastFrame == null ? null : Timestamp.from(lastFrame));
    }

    @Test
    void aHopIsDueWhenNoFrameExistsOrTheNewestIsOlderThanTheInterval() {
        assertTrue(ApiRunSetHeartbeatPublisher.isDue(null, NOW, 15),
                "a stream with no frame at all is due at once");
        assertTrue(ApiRunSetHeartbeatPublisher.isDue(Timestamp.from(NOW.minusSeconds(20)), NOW, 15));
        assertFalse(ApiRunSetHeartbeatPublisher.isDue(Timestamp.from(NOW.minusSeconds(5)), NOW, 15),
                "a fresh frame suppresses the next heartbeat");
    }

    @Test
    void onlyTheStaleWaitingHopReceivesAFrame() {
        List<ApiRunSetHeartbeatPublisher.WaitingHop> hops = List.of(
                hop(501L, 2, 5, 60L, NOW.minusSeconds(60)),
                hop(600L, 1, 3, 4L, NOW.minusSeconds(3)));

        int written = publisher().publishDueHeartbeats(NOW, hops);

        assertEquals(1, written, "exactly one set was silent long enough");
        ArgumentCaptor<Object[]> row = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc, times(1)).update(anyString(), row.capture());
        Object[] frame = row.getValue();
        assertEquals(ApiRunEventTrail.JOB_KIND, frame[0]);
        assertEquals("501", frame[1], "heartbeat joins the set stream anchor");
        assertEquals("501", frame[2], "and reuses the same run token");
        assertEquals("step", frame[3], "a heartbeat is a progress note, not an end mark");
        assertTrue(String.valueOf(frame[4]).contains("2/5"),
                "summary names the waiting hop and its total: " + frame[4]);
    }

    @Test
    void aFullyFreshRoundWritesNothing() {
        List<ApiRunSetHeartbeatPublisher.WaitingHop> hops = List.of(hop(600L, 1, 3, 4L, NOW.minusSeconds(3)));

        assertEquals(0, publisher().publishDueHeartbeats(NOW, hops));
        verify(jdbc, never()).update(anyString(), org.mockito.ArgumentMatchers.<Object[]>any());
    }
}
