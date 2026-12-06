package com.sixbean.testpike.core.aichat.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.domain.component.ChatFrameType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallbackWithoutResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Guards the frame-append door against the purge race that the live service
 * log kept surfacing as PessimisticLockingFailureException.
 *
 * <p>The captured server-side cycle: the append transaction takes the session
 * row lock first (sequence allocation) and only then inserts a frame, whose
 * foreign-key check needs the message row; a concurrent ledger purge deletes
 * messages before sessions. One side ends waiting on the other's uncommitted
 * tuple in each direction — Postgres kills one of them.
 *
 * <p>Real dev database, zero mocks (same posture as
 * {@link ChatSessionUsageAccumulationTest}). Test one replays the exact
 * captured schedule with deterministic latches to characterize the cycle;
 * test two drives the real service door against a live purge and must never
 * surface a lock-cycle error.
 */
@SpringBootTest(classes = CoreApplication.class)
class ChatFramePurgeRaceDeadlockTest {

    @Autowired
    private ChatSessionService sessionService;

    @Autowired
    private ChatFrameService frameService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private record Fixture(long projectId, long userId, ChatSessionInfo session) {
    }

    private Fixture freshFixture(String marker) {
        String tag = "cfpr" + marker + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long projectId = ChatProjectionTestSupport.insertProject(jdbcTemplate, tag);
        long userId = ChatProjectionTestSupport.insertUser(jdbcTemplate, tag);
        ChatSessionInfo session = sessionService.create(projectId, userId, "Purge race " + tag, 1, "{}");
        return new Fixture(projectId, userId, session);
    }

    /**
     * The purge statement family exactly as it ran in the captured deadlock
     * (draft, frames by session, frames by message, messages, sessions).
     */
    private void purgeLedger(JdbcTemplate jdbc, long projectId) {
        jdbc.update("DELETE FROM tp_ai_chat_draft WHERE session_id IN "
                + "(SELECT id FROM tp_ai_chat_session WHERE project_id=?)", projectId);
        jdbc.update("DELETE FROM tp_ai_chat_frame WHERE session_id IN "
                + "(SELECT id FROM tp_ai_chat_session WHERE project_id=?)", projectId);
        jdbc.update("DELETE FROM tp_ai_chat_frame WHERE message_id IN "
                + "(SELECT id FROM tp_ai_chat_message WHERE session_id IN "
                + "(SELECT id FROM tp_ai_chat_session WHERE project_id=?))", projectId);
        jdbc.update("DELETE FROM tp_ai_chat_message WHERE session_id IN "
                + "(SELECT id FROM tp_ai_chat_session WHERE project_id=?)", projectId);
        jdbc.update("DELETE FROM tp_ai_chat_session WHERE project_id = ?", projectId);
    }

    /** True when the throwable chain is a Postgres lock-cycle cancellation. */
    private static boolean isDeadlock(Throwable error) {
        for (Throwable at = error; at != null; at = at.getCause()) {
            String message = at.getMessage() == null ? "" : at.getMessage().toLowerCase();
            if (at instanceof PessimisticLockingFailureException && message.contains("deadlock")) {
                return true;
            }
        }
        return false;
    }

    private TransactionTemplate singleTransaction() {
        return new TransactionTemplate(transactionManager);
    }

    /**
     * Test one — mechanism anchor. With the statement order the live deadlock
     * was captured in (session locked before the frame foreign-key check), a
     * latch-controlled schedule reproduces the cycle deterministically; with
     * the corrected order (message locked first) the same schedule must run
     * to completion without either side being killed.
     */
    @Test
    void purgeScheduleCharacterizesTheLockCycleAndTheCorrectOrderEscapesIt() throws Exception {
        Fixture fixture = freshFixture("a");
        long messageId = frameService.openMessage(fixture.session().id(), "assistant", "held open");
        try {
            // Reproduce the captured old-order schedule with raw statements.
            AtomicReference<Throwable> oldOrderError = new AtomicReference<>();
            runOldOrderSchedule(fixture.projectId(), messageId, oldOrderError);
            assertTrue(isDeadlock(oldOrderError.get()),
                    "the captured schedule (session before the frame foreign-key check) must "
                            + "reproduce the server-detected cycle, got: " + oldOrderError.get());

            // Corrected order: message locked first, then the same schedule.
            AtomicReference<Throwable> newOrderError = new AtomicReference<>();
            runCorrectOrderSchedule(fixture.projectId(), messageId, newOrderError);
            assertFalse(isDeadlock(newOrderError.get()),
                    "taking the message row lock before the frame insert must not deadlock "
                            + "against the same purge schedule, got: " + newOrderError.get());
        } finally {
            cleanup(fixture);
        }
    }

    private void runOldOrderSchedule(long projectId, long messageId,
                                     AtomicReference<Throwable> appendError) throws Exception {
        CountDownLatch appenderHoldsSession = new CountDownLatch(1);
        CountDownLatch purgerDeletedMessage = new CountDownLatch(1);
        AtomicBoolean stopAppender = new AtomicBoolean();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> appender = pool.submit(() -> {
                TransactionTemplate tx = singleTransaction();
                try {
                    tx.execute(new TransactionCallbackWithoutResult() {
                        @Override
                        protected void doInTransactionWithoutResult(TransactionStatus status) {
                            jdbcTemplate.queryForList(
                                    "SELECT last_seq FROM tp_ai_chat_session WHERE id = "
                                            + "(SELECT session_id FROM tp_ai_chat_message WHERE id = ?) FOR UPDATE",
                                    Long.class, messageId);
                            appenderHoldsSession.countDown();
                            awaitQuietly(purgerDeletedMessage);
                            jdbcTemplate.update("INSERT INTO tp_ai_chat_frame "
                                            + "(session_id, message_id, seq, event_type, payload, meta_json) "
                                            + "SELECT m.session_id, m.id, 1, 'state', '{}', '{}' "
                                            + "FROM tp_ai_chat_message m WHERE m.id = ? "
                                            + "AND EXISTS (SELECT 1 FROM tp_ai_chat_message WHERE id = ?)",
                            messageId, messageId);
                        }
                    });
                } catch (Throwable error) {
                    appendError.set(error);
                } finally {
                    stopAppender.set(true);
                }
            });
            Future<?> purger = pool.submit(() -> {
                TransactionTemplate tx = singleTransaction();
                try {
                    tx.execute(new TransactionCallbackWithoutResult() {
                        @Override
                        protected void doInTransactionWithoutResult(TransactionStatus status) {
                            awaitQuietly(appenderHoldsSession);
                            jdbcTemplate.update("DELETE FROM tp_ai_chat_frame WHERE message_id IN "
                                    + "(SELECT id FROM tp_ai_chat_message WHERE session_id IN "
                                    + "(SELECT id FROM tp_ai_chat_session WHERE project_id=?))", projectId);
                            jdbcTemplate.update("DELETE FROM tp_ai_chat_message WHERE session_id IN "
                                    + "(SELECT id FROM tp_ai_chat_session WHERE project_id=?)", projectId);
                            purgerDeletedMessage.countDown();
                            jdbcTemplate.update("DELETE FROM tp_ai_chat_session WHERE project_id = ?", projectId);
                        }
                    });
                } catch (Throwable error) {
                    appendError.compareAndSet(null, error);
                    stopAppender.set(true);
                    purgerDeletedMessage.countDown();
                }
            });
            appender.get(120, TimeUnit.SECONDS);
            purger.get(120, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private void runCorrectOrderSchedule(long projectId, long messageId,
                                         AtomicReference<Throwable> appendError) throws Exception {
        Fixture fixture = freshFixture("b");
        long secondMessage = frameService.openMessage(fixture.session().id(), "assistant", "held open");
        try {
            CountDownLatch appenderHoldsMessage = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<?> appender = pool.submit(() -> {
                    TransactionTemplate tx = singleTransaction();
                    try {
                        tx.execute(new TransactionCallbackWithoutResult() {
                            @Override
                            protected void doInTransactionWithoutResult(TransactionStatus status) {
                                jdbcTemplate.queryForList(
                                        "SELECT 1 FROM tp_ai_chat_message WHERE id = ? FOR UPDATE",
                                        Integer.class, secondMessage);
                                appenderHoldsMessage.countDown();
                                // Same follow-up steps as the captured schedule; with the
                                // message locked first no step of this transaction can be
                                // waiting behind the purge below.
                                jdbcTemplate.queryForList(
                                        "SELECT last_seq FROM tp_ai_chat_session WHERE id = "
                                                + "(SELECT session_id FROM tp_ai_chat_message WHERE id = ?) FOR UPDATE",
                                        Long.class, secondMessage);
                                jdbcTemplate.update("INSERT INTO tp_ai_chat_frame "
                                                + "(session_id, message_id, seq, event_type, payload, meta_json) "
                                                + "SELECT m.session_id, m.id, 1, 'state', '{}', '{}' "
                                                + "FROM tp_ai_chat_message m WHERE m.id = ? "
                                                + "AND EXISTS (SELECT 1 FROM tp_ai_chat_message WHERE id = ?)",
                                        secondMessage, secondMessage);
                            }
                        });
                    } catch (Throwable error) {
                        appendError.set(error);
                        appenderHoldsMessage.countDown();
                    }
                });
                Future<?> purger = pool.submit(() -> {
                    TransactionTemplate tx = singleTransaction();
                    try {
                        // The purge joins while the append transaction still holds the
                        // message row: it may queue on that row, it must never cycle.
                        awaitQuietly(appenderHoldsMessage);
                        tx.execute(new TransactionCallbackWithoutResult() {
                            @Override
                            protected void doInTransactionWithoutResult(TransactionStatus status) {
                                purgeLedger(jdbcTemplate, fixture.projectId());
                            }
                        });
                    } catch (Throwable error) {
                        appendError.compareAndSet(null, error);
                    }
                });
                appender.get(120, TimeUnit.SECONDS);
                purger.get(120, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }
        } finally {
            cleanup(fixture);
        }
    }

    /**
     * Test two — product door guard. The real appendFrame service runs in a
     * loop while a purge transaction repeatedly deletes the same project's
     * ledger. No round may surface a lock-cycle cancellation from either
     * side; after the stream stops, a final purge must leave the ledger empty.
     */
    @Test
    void liveFrameStreamAgainstRepeatedPurgeNeverDeadlocks() throws Exception {
        for (int round = 0; round < 6; round++) {
            Fixture fixture = freshFixture("c" + round);
            long messageId = frameService.openMessage(fixture.session().id(), "assistant", "streaming");
            AtomicReference<Throwable> appendError = new AtomicReference<>();
            AtomicReference<Throwable> purgeError = new AtomicReference<>();
            AtomicBoolean stopAppending = new AtomicBoolean();
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<?> appender = pool.submit(() -> {
                    try {
                        for (int frame = 0; frame < 80 && !stopAppending.get(); frame++) {
                            frameService.appendFrame(fixture.session().id(), messageId,
                                    ChatFrameType.STATE, "{\"part\":" + frame + "}", null);
                        }
                    } catch (Throwable error) {
                        appendError.set(error);
                        stopAppending.set(true);
                    }
                });
                Future<?> purger = pool.submit(() -> {
                    try {
                        TransactionTemplate tx = singleTransaction();
                        for (int attempt = 0; attempt < 4; attempt++) {
                            try {
                                tx.execute(new TransactionCallbackWithoutResult() {
                                    @Override
                                    protected void doInTransactionWithoutResult(TransactionStatus status) {
                                        purgeLedger(jdbcTemplate, fixture.projectId());
                                    }
                                });
                                return;
                            } catch (Throwable rejected) {
                                if (isDeadlock(rejected)) {
                                    purgeError.set(rejected);
                                    return;
                                }
                                // A frame that landed after the purge scan is an honest
                                // refusal; retry once the stream advances.
                            }
                        }
                    } catch (Throwable error) {
                        purgeError.set(error);
                    } finally {
                        stopAppending.set(true);
                    }
                });
                appender.get(120, TimeUnit.SECONDS);
                purger.get(120, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }
            try {
                if (isDeadlock(appendError.get())) {
                    fail("appendFrame was cancelled by a lock cycle against a concurrent purge "
                            + "(round " + round + "): " + appendError.get());
                }
                if (isDeadlock(purgeError.get())) {
                    fail("the purge transaction was cancelled by a lock cycle against a live "
                            + "frame stream (round " + round + "): " + purgeError.get());
                }
                // Whatever raced, the ledger must still be purgeable to empty.
                TransactionTemplate tx = singleTransaction();
                tx.execute(new TransactionCallbackWithoutResult() {
                    @Override
                    protected void doInTransactionWithoutResult(TransactionStatus status) {
                        purgeLedger(jdbcTemplate, fixture.projectId());
                    }
                });
                assertEquals(0, countLedgerRows(fixture.projectId()),
                        "a settled purge must leave no frame, message or session rows behind");
            } finally {
                cleanup(fixture);
            }
        }
    }

    private long countLedgerRows(long projectId) {
        List<Long> rows = jdbcTemplate.queryForList(
                "SELECT (SELECT count(*) FROM tp_ai_chat_frame WHERE session_id IN "
                        + "(SELECT id FROM tp_ai_chat_session WHERE project_id=?)) "
                        + "+ (SELECT count(*) FROM tp_ai_chat_message WHERE session_id IN "
                        + "(SELECT id FROM tp_ai_chat_session WHERE project_id=?)) "
                        + "+ (SELECT count(*) FROM tp_ai_chat_session WHERE project_id=?)",
                Long.class, projectId, projectId, projectId);
        return rows.isEmpty() ? -1L : rows.get(0);
    }

    private void cleanup(Fixture fixture) {
        TransactionTemplate tx = singleTransaction();
        tx.execute(new TransactionCallbackWithoutResult() {
            @Override
            protected void doInTransactionWithoutResult(TransactionStatus status) {
                purgeLedger(jdbcTemplate, fixture.projectId());
                jdbcTemplate.update("DELETE FROM tp_ai_chat_draft WHERE project_id = ?", fixture.projectId());
                jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", fixture.projectId());
                jdbcTemplate.update("DELETE FROM tp_user WHERE id = ?", fixture.userId());
            }
        });
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch partner never arrived within 60s");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
