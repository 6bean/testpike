package com.sixbean.testpike.core.aichat.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.domain.service.ChatFrameService;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionService;
import com.sixbean.testpike.core.config.domain.component.StallWindowParser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stall sweep for abandoned streaming chat turns (chat ledger honesty).
 * <p>A turn row rides tp_ai_chat_message.status='streaming' until the client
 * closes or aborts it. When the stream dies mid-flight (browser closed,
 * service restart) nobody settles the row: the live database accumulated
 * 1553 hung turns since 2026-09-14, and every consumer of the ledger has to
 * exclude 'streaming' forever. The sweeper seals turns whose last frame
 * (or whose own created_at, when no frame landed) is idle past the hot-reload
 * window, keeping the partial body exactly as the user watched it.
 * <p>Real dev database, zero mocks (same posture as ChatFrameProtocolTest).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = "testpike.scheduling.enabled=true")
class ChatTurnStallSweeperTest {

    @Autowired
    private ChatTurnStallSweeper sweeper;

    @Autowired
    private ChatFrameService frameService;

    @Autowired
    private ChatSessionService sessionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private record Fixture(long projectId, long userId, long sessionId, ChatSessionInfo session) {
    }

    private Fixture freshFixture(String tag) {
        long projectId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1) RETURNING id",
                Long.class, tag, tag.substring(0, Math.min(tag.length(), 18)));
        long userId = jdbcTemplate.queryForObject("""
                INSERT INTO tp_user (username, password_hash, display_name, role, status)
                VALUES (?, '$2a$10$x', ?, 1, 1) RETURNING id
                """, Long.class, tag, tag);
        ChatSessionInfo session = sessionService.create(projectId, userId, "Stall sweep " + tag,
                1, "{\"route\":\"/cases\"}");
        return new Fixture(projectId, userId, session.id(), session);
    }

    private void dropFixture(Fixture f) {
        ChatLedgerPurgeSupport.purge(jdbcTemplate, f.projectId());
        jdbcTemplate.update("DELETE FROM tp_user WHERE id = ?", f.userId());
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", f.projectId());
    }

    private void markIdle(long messageId, String idleInterval) {
        jdbcTemplate.update("UPDATE tp_ai_chat_message SET created_at = now() - interval '"
                + idleInterval + "' WHERE id = ?", messageId);
        jdbcTemplate.update("UPDATE tp_ai_chat_frame SET created_at = now() - interval '"
                + idleInterval + "' WHERE message_id = ?", messageId);
    }

    private Map<String, Object> messageRow(long messageId) {
        return jdbcTemplate.queryForMap(
                "SELECT status, content, seq_to FROM tp_ai_chat_message WHERE id = ?", messageId);
    }

    @Test
    void idleAssistantTurnSealsToAbortedKeepingThePartialBody() {
        String tag = "stall-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Fixture f = freshFixture(tag);
        try {
            long messageId = frameService.openMessage(f.sessionId(), "assistant", null);
            frameService.appendFrame(f.sessionId(), messageId, ChatFrameType.DELTA,
                    "half an answer", "{}");
            markIdle(messageId, "2 hours");

            int sealed = sweeper.sweepWithWindow(60);

            assertTrue(sealed >= 1, "the idle fixture turn must be reclaimed this round");
            Map<String, Object> row = messageRow(messageId);
            assertEquals("aborted", row.get("status"),
                    "an abandoned answer never pretends completion — it lands aborted");
            assertEquals("half an answer", row.get("content"),
                    "the partial body the user watched stays readable");
            assertNotNull(row.get("seq_to"), "the frame window is sealed");
        } finally {
            dropFixture(f);
        }
    }

    @Test
    void freshStreamingTurnStaysOpen() {
        String tag = "stall-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Fixture f = freshFixture(tag);
        try {
            long messageId = frameService.openMessage(f.sessionId(), "assistant", null);

            sweeper.sweepWithWindow(60);

            assertEquals("streaming", messageRow(messageId).get("status"),
                    "a turn that just opened is never swept by an idle window of 60 minutes");
        } finally {
            dropFixture(f);
        }
    }

    @Test
    void idleUserQuestionTurnSealsToDone() {
        String tag = "stall-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Fixture f = freshFixture(tag);
        try {
            long messageId = frameService.openMessage(f.sessionId(), "user", "the question text");
            markIdle(messageId, "2 hours");

            sweeper.sweepWithWindow(60);

            Map<String, Object> row = messageRow(messageId);
            assertEquals("done", row.get("status"),
                    "the question was complete on arrival — its honest terminal is done");
            assertEquals("the question text", row.get("content"));
        } finally {
            dropFixture(f);
        }
    }

    @Test
    void nonPositiveWindowRefusesTheSweepInsteadOfSealingEverything() {
        String tag = "stall-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Fixture f = freshFixture(tag);
        try {
            long messageId = frameService.openMessage(f.sessionId(), "assistant", null);
            markIdle(messageId, "2 hours");

            int sealed = sweeper.sweepWithWindow(0);

            assertEquals(0, sealed, "a mistyped zero window must never mean 'seal all turns'");
            assertEquals("streaming", messageRow(messageId).get("status"));
        } finally {
            dropFixture(f);
        }
    }

    @Test
    void unreadableWindowFallsBackToTheSeededDefault() {
        int seeded = ChatTurnStallSweeper.TURN_STALL_DEFAULT_MINUTES;
        assertEquals(seeded, StallWindowParser.parse("  ", seeded));
        assertEquals(seeded, StallWindowParser.parse("abc", seeded));
        assertEquals(45, StallWindowParser.parse("45", seeded));
        assertEquals(-1, StallWindowParser.parse("-1", seeded));
    }

    @Test
    void sweepIdleTurnsReadsTheHotWindowAndRunsAgainstRealRows() {
        // The cron entry reads the seeded key fresh on every run; a full pass
        // must succeed and settle every idle turn, so after one round no
        // streaming row older than the window survives the ledger.
        sweeper.sweepIdleTurns();
        Integer hung = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_ai_chat_message m WHERE m.status = 'streaming'"
                        + " AND COALESCE((SELECT max(f.created_at) FROM tp_ai_chat_frame f"
                        + "      WHERE f.message_id = m.id), m.created_at)"
                        + " < now() - make_interval(mins => ?)",
                Integer.class, ChatTurnStallSweeper.TURN_STALL_DEFAULT_MINUTES);
        assertNotNull(hung);
        assertEquals(0, hung.intValue(), "backlog converges through the registered sweep door");
        // A row opened right after the sweep stays open (no seal-everything).
        String tag = "stall-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Fixture f = freshFixture(tag);
        try {
            long messageId = frameService.openMessage(f.sessionId(), "assistant", null);
            assertTrue(sweeper.sweepIdleTurns() >= 0);
            assertEquals("streaming", messageRow(messageId).get("status"));
            assertNull(messageRow(messageId).get("seq_to"));
        } finally {
            dropFixture(f);
        }
    }
}
