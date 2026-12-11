package com.sixbean.testpike.core.aichat.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.service.ChatFrameService;
import com.sixbean.testpike.core.config.domain.component.StallWindowParser;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import com.sixbean.testpike.core.sched.domain.component.SweepGuard;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Stall sweep for abandoned streaming chat turns (R57 paired-release path for
 * the message ledger: every turn opened by {@code openMessage} ends either at
 * the client's close/abort door or here).
 * <p>Why this class exists: a turn row rides tp_ai_chat_message.status
 * 'streaming' until the browser closes it. When the stream dies mid-flight
 * (tab closed, service restart, killed upstream call) nobody settles the row —
 * the live database accumulated 1553 hung turns over three months, and every
 * ledger consumer (evolution signals, undo drafts, regression runners) has to
 * exclude 'streaming' while retention can never reach an open turn.
 * <p>Posture notes (AiTaskRunningStallSweeper precedent):
 * <ul>
 * <li>heartbeat/decision separation: the cron fires every five minutes; the
 * decision point is each row's last frame time (falling back to its own
 * created_at when no frame landed) against the window read fresh on every
 * run (hot-reload key ai.chat.turn-stall-minutes, seeded 30);</li>
 * <li>fail-closed parsing: blank/garbage falls back to the seeded default; a
 * non-positive window refuses the sweep instead of sealing every in-flight
 * turn (a mistyped "0" must never mean "end all conversations");</li>
 * <li>no second status-write path: candidates come from a read-only SELECT
 * and every settle rides the existing doors — user questions close as done
 * (the text arrived whole), assistant turns abort (the partial stays, the
 * answer never pretends completion); a row settled concurrently throws at the
 * door and is skipped;</li>
 * <li>the business entry is shared with the tests — the @Scheduled method
 * only adds catch + JobRunner alert.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ChatTurnStallSweeper {

    private static final Logger log = LoggerFactory.getLogger(ChatTurnStallSweeper.class);

    /** Hot-reload key holding the idle window in minutes (V880 seeds 30). */
    public static final String TURN_STALL_MINUTES_KEY = "ai.chat.turn-stall-minutes";

    /** Seeded default; fail-closed fallback for unreadable values. */
    static final int TURN_STALL_DEFAULT_MINUTES = 30;

    private final NamedParameterJdbcTemplate jdbc;
    private final ConfigService configService;
    private final ChatFrameService frameService;
    private final JobRunner jobRunner;

    public ChatTurnStallSweeper(NamedParameterJdbcTemplate jdbc,
                                ConfigService configService,
                                ChatFrameService frameService,
                                JobRunner jobRunner) {
        this.jdbc = jdbc;
        this.configService = configService;
        this.frameService = frameService;
        this.jobRunner = jobRunner;
    }

    /** Periodic reclaim of turns idle past the freshly read window. */
    @SchedulerLock(name = "chatTurnStallSweep", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5S")
    @Scheduled(cron = "${testpike.chat.turn-stall-cron:0 */5 * * * *}")
    public void sweep() {
        SweepGuard.guarded(log, "stalled-chat-turn sweep", "chatTurnStallSweep",
                jobRunner, this::sweepIdleTurns);
    }

    /**
     * One reclaim round against the hot window (business entry shared by the
     * cron guard and the tests).
     *
     * @return turn rows settled to a terminal status this round
     */
    public int sweepIdleTurns() {
        String seeded = String.valueOf(TURN_STALL_DEFAULT_MINUTES);
        return sweepWithWindow(StallWindowParser.parse(
                configService.getValue(TURN_STALL_MINUTES_KEY, seeded),
                TURN_STALL_DEFAULT_MINUTES));
    }

    /**
     * Settle streaming rows idle for more than {@code minutes}. Non-positive
     * windows are refused (keep-everything semantics — never seal-everything).
     * Every settle rides the existing close/abort doors, so a row the client
     * settled between the SELECT and the door call is skipped by the state
     * guard instead of clobbering a live status.
     */
    public int sweepWithWindow(int minutes) {
        if (minutes <= 0) {
            log.warn("chat turn stall window invalid (minutes={}): this round refuses to sweep, "
                    + "all open turns stay", minutes);
            return 0;
        }
        List<Map<String, Object>> stale = jdbc.queryForList(
                "SELECT m.id, m.role FROM tp_ai_chat_message m "
                        + "WHERE m.status = 'streaming' "
                        + "AND COALESCE((SELECT max(f.created_at) FROM tp_ai_chat_frame f "
                        + "      WHERE f.message_id = m.id), m.created_at) "
                        + "< now() - make_interval(mins => :minutes) "
                        + "ORDER BY m.id",
                new MapSqlParameterSource("minutes", minutes));
        int sealed = 0;
        for (Map<String, Object> row : stale) {
            long id = ((Number) row.get("id")).longValue();
            try {
                if ("user".equals(row.get("role"))) {
                    frameService.closeMessage(id, "done");
                } else {
                    frameService.abort(id);
                }
                sealed++;
            } catch (ServiceException e) {
                // The client settled the row between passes: honest skip,
                // never a second status path.
                log.info("chat turn #{} was closed between passes, skipped ({})", id, e.getMessage());
            }
        }
        return sealed;
    }
}
