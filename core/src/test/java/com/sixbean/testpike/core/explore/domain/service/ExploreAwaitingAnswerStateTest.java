package com.sixbean.testpike.core.explore.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.explore.api.dto.ExploreCreateInput;
import com.sixbean.testpike.core.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Awaiting-answer state contract for explore sessions: a session paused for a
 * clarification question is not terminal (redelivery and resume gates must let
 * it through), it stays cancellable as a soft stop, and the terminal lock keeps
 * guarding sessions that really finished.
 */
@SpringBootTest(classes = CoreApplication.class)
class ExploreAwaitingAnswerStateTest {

    private static final String GOAL = "confirm the checkout flow";

    @Autowired
    private ExploreService exploreService;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long projectId;

    @BeforeEach
    void anchorProject() {
        // Fixture-scoped teardown only (never truncate shared factory tables).
        SharedDbFixtureSweep.byProject(jdbcTemplate,
                SharedDbFixtureSweep.projectIdByCode(jdbcTemplate, "EXP-AWAIT"));
        projectId = projectService.create(1L,
                new ProjectCreateInput("awaiting answer project", "EXP-AWAIT", "zh-CN", "P1", null));
    }

    private long newSession() {
        return exploreService.create(1L, projectId,
                new ExploreCreateInput(GOAL, "http://localhost:5173"));
    }

    @Test
    void awaitingAnswerIsNotTerminalInView() {
        ExploreSessionView view = new ExploreSessionView();
        view.setStatus(ExploreSessionView.STATUS_AWAITING_ANSWER);
        assertEquals(6, ExploreSessionView.STATUS_AWAITING_ANSWER,
                "awaiting-answer keeps the next free status code in the session dictionary");
        assertFalse(view.isTerminal(), "awaiting answer must not read as finished");

        view.setStatus(ExploreSessionView.STATUS_RUNNING);
        assertFalse(view.isTerminal());

        int[] terminal = {
                ExploreSessionView.STATUS_DONE,
                ExploreSessionView.STATUS_BUDGET_STOP,
                ExploreSessionView.STATUS_PARTIAL,
                ExploreSessionView.STATUS_CANCELLED};
        for (int status : terminal) {
            view.setStatus(status);
            assertTrue(view.isTerminal(), "status " + status + " must stay terminal");
        }
    }

    @Test
    void awaitingAnswerAcceptedThenResumesToRunning() {
        long id = newSession();
        assertEquals(ExploreSessionView.STATUS_AWAITING_ANSWER,
                exploreService.updateStatus(id, ExploreSessionView.STATUS_AWAITING_ANSWER).getStatus(),
                "the loop side must be able to park the session for an answer");
        assertEquals(ExploreSessionView.STATUS_RUNNING,
                exploreService.updateStatus(id, ExploreSessionView.STATUS_RUNNING).getStatus(),
                "an answer resumes the session: awaiting must not be locked as terminal");
    }

    @Test
    void awaitingAnswerStaysCancellableAsSoftStop() {
        long id = newSession();
        exploreService.updateStatus(id, ExploreSessionView.STATUS_AWAITING_ANSWER);
        exploreService.cancel(id);
        assertEquals(ExploreSessionView.STATUS_CANCELLED, exploreService.get(id).getStatus(),
                "cancel on an awaiting session is a soft stop, not a row delete");
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT id FROM tp_explore_session WHERE id = ?", Long.class, id),
                "the session row must survive cancellation");
    }

    @Test
    void terminalLockStillRejectsChangesAfterCompletion() {
        long id = newSession();
        exploreService.updateStatus(id, ExploreSessionView.STATUS_DONE);
        ServiceException rejected = assertThrows(ServiceException.class,
                () -> exploreService.updateStatus(id, ExploreSessionView.STATUS_AWAITING_ANSWER),
                "a finished session cannot be reopened for questions");
        assertTrue(rejected.getMessageKey() != null,
                "the rejection keeps a localizable reason");
        assertEquals(ExploreSessionView.STATUS_DONE, exploreService.get(id).getStatus());
    }
}
