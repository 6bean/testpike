package com.sixbean.testpike.aiservice.aichat.domain.component;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Wall-clock deadline cap for ONE dialog run.
 *
 * Why a timer thread instead of a per-hop socket bound: a provider that
 * keeps the stream alive with silent drip frames resets every inter-line
 * idle guard, and the JDK request timeout stops at the response headers —
 * the body segment was uncapped, so a wedged turn stayed open for ~2h with
 * no terminal frame, no user-visible failure and no error log. This guard
 * runs on its own thread, so the honest terminal lands even while the run
 * thread is blocked anywhere inside the turn.
 *
 * Lifecycle (R57): armed per turn, always closed by the caller in a
 * try-with-resources or finally — a completed turn cancels its slot. The
 * timer pool is ONE shared daemon thread (never per-turn), so N concurrent
 * turns hold N scheduled slots that each expire at their own deadline, and
 * the JVM never keeps a non-daemon thread alive.
 *
 * Contract with the caller: {@link #exceeded()} means the terminal action
 * already sealed the ledger — the run thread must then add nothing more
 * (no done seal, no extra frame) and simply unwind.
 */
public final class ChatRunDeadlineGuard implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ChatRunDeadlineGuard.class);

    private static final ScheduledExecutorService TIMER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "ai-chat-run-deadline");
                thread.setDaemon(true);
                return thread;
            });

    private final AtomicBoolean exceeded = new AtomicBoolean();
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile ScheduledFuture<?> armed;

    private ChatRunDeadlineGuard() {
    }

    /**
     * Arm the cap for one turn. {@code honestTerminal} runs exactly once,
     * on the timer thread, when the deadline passes before {@link #close()}:
     * it writes the keyed refusal frame and seals the message row. A failure
     * inside it is journaled as a warn only — the breach flag stays raised
     * so the ledger side (core sweeper) remains the second line of defence,
     * and the shared timer thread never dies with the flag unset.
     */
    public static ChatRunDeadlineGuard arm(Duration deadline, Runnable honestTerminal) {
        ChatRunDeadlineGuard guard = new ChatRunDeadlineGuard();
        guard.armed = TIMER.schedule(() -> {
            if (guard.exceeded.compareAndSet(false, true)) {
                try {
                    honestTerminal.run();
                } catch (RuntimeException breach) {
                    log.warn("Chat run deadline terminal write failed, ledger sweeper will seal the turn",
                            breach);
                }
            }
        }, Math.max(1L, deadline.toMillis()), TimeUnit.MILLISECONDS);
        return guard;
    }

    /** True once the cap fired and the terminal action owns the seal. */
    public boolean exceeded() {
        return exceeded.get();
    }

    /** True when the caller closed the guard before the cap fired (normal completion). */
    public boolean cancelled() {
        return cancelled.get();
    }

    @Override
    public void close() {
        ScheduledFuture<?> slot = armed;
        if (!exceeded.get() && slot != null && slot.cancel(false)) {
            cancelled.set(true);
        }
    }
}
