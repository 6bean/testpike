package com.sixbean.testpike.core.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

/**
 * Shared roam fixture teardown (single source): the roam run rows and the walk
 * session rows every roam test books. Callers still delete their own extra rows
 * (cases, drafts, elements) and sweep the fixture projects afterwards, so this
 * helper never guesses what a given test owns.
 */
public final class RoamFixtureSweep {

    private RoamFixtureSweep() {
    }

    /**
     * Remove the roam runs of the fixture (anomalies cascade through the same
     * door as the product reads them) and the sessions they opened, then reset
     * both id lists so a second call is a no-op.
     */
    public static void releaseRunsAndSessions(JdbcTemplate jdbc,
                                              List<Long> runIds,
                                              List<Long> sessionIds) {
        for (Long runId : runIds) {
            jdbc.update("DELETE FROM tp_roam_anomaly WHERE roam_run_id = ?", runId);
            jdbc.update("DELETE FROM tp_roam_run WHERE id = ?", runId);
        }
        for (Long sessionId : sessionIds) {
            jdbc.update("DELETE FROM tp_explore_step WHERE session_id = ?", sessionId);
            jdbc.update("DELETE FROM tp_explore_session WHERE id = ?", sessionId);
        }
        runIds.clear();
        sessionIds.clear();
    }
}
