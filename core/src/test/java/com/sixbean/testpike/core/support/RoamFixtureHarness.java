package com.sixbean.testpike.core.support;

import com.sixbean.testpike.core.explore.domain.component.RoamAnomalyLedger;
import com.sixbean.testpike.core.explore.domain.component.RoamDispatch;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One fixture door for roam tests (shared single source): open a project,
 * dispatch a roam run, book an anomaly on the ledger, and release every row the
 * fixture touched. Callers keep their own extra deletes (cases, drafts) so the
 * harness never guesses what a given test owns.
 */
@Component
public class RoamFixtureHarness {

    private final List<Long> projectIds = new ArrayList<>();
    private final List<Long> runIds = new ArrayList<>();
    private final List<Long> sessionIds = new ArrayList<>();

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private RoamDispatch roamDispatch;
    @Autowired
    private RoamAnomalyLedger roamAnomalyLedger;

    /** A throwaway project owned by the seed operator. */
    public long openProject(String namePrefix) {
        String code = UUID.randomUUID().toString().substring(0, 8);
        return ProjectFixtureRig.create(jdbcTemplate, projectService, 1L, projectIds,
                namePrefix + code, code);
    }

    /** A running roam row with its walk session (the dispatch books both). */
    public long openRun(long projectId, String goal, String startUrl) {
        long runId = roamDispatch.dispatch(1L, projectId, goal, startUrl, null);
        runIds.add(runId);
        sessionIds.add(sessionOf(runId));
        return runId;
    }

    /** One anomaly of the run on the shared door (dedup anchor left to the door). */
    public long bookAnomaly(long runId, long projectId, String kind, String pageUrl,
                            Map<String, Object> evidence) {
        return roamAnomalyLedger.record(projectId, runId, sessionOf(runId),
                kind, pageUrl, null, evidence);
    }

    public long sessionOf(long runId) {
        Long sessionId = jdbcTemplate.queryForObject(
                "SELECT explore_session_id FROM tp_roam_run WHERE id = ?", Long.class, runId);
        return sessionId == null ? 0L : sessionId;
    }

    public String statusOf(long anomalyId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM tp_roam_anomaly WHERE id = ?", String.class, anomalyId);
    }

    public List<String> statusesOf(long runId) {
        return jdbcTemplate.queryForList(
                "SELECT status FROM tp_roam_anomaly WHERE roam_run_id = ? ORDER BY id",
                String.class, runId);
    }

    /** Remove the runs, their anomalies and the walk sessions this harness opened. */
    public void release() {
        RoamFixtureSweep.releaseRunsAndSessions(jdbcTemplate, runIds, sessionIds);
        ProjectFixtureRig.sweep(jdbcTemplate, projectIds);
        projectIds.clear();
    }

    public List<Long> projectIds() {
        return projectIds;
    }
}
