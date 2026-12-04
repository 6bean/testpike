package com.sixbean.testpike.admin.requirement.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.cases.infrastructure.remote.client.StubCoreCaseClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.project.infrastructure.remote.client.StubCoreProjectClient;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementAnchorSweepView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementReanchorView;
import com.sixbean.testpike.admin.requirement.infrastructure.remote.client.StubCoreRequirementClient;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Source-anchor relink bridge: the two admin doors forward to the core service
 * under the same domain write gate as edit/delete, and a member without the
 * project lead role is refused before any core call happens.
 */
class RequirementReanchorBridgeTest {

    private static final long PROJECT_ID = 7L;
    private static final long REQ_ID = 200L;
    private static final long DOC_ID = 10547L;

    private final StubCoreProjectClient projectClient = new StubCoreProjectClient();
    private final ProjectAccessGuard guard = new ProjectAccessGuard(projectClient);
    private final StubCoreRequirementClient requirementClient = new StubCoreRequirementClient();
    private final StubCoreCaseClient caseClient = new StubCoreCaseClient();
    private final RequirementController controller =
            new RequirementController(requirementClient, caseClient, guard);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void login(String... roles) {
        UserContext.set(new CurrentUser(1L, "u1", "U", "D", List.of(roles),
                System.currentTimeMillis() + 3600_000, null));
    }

    @Test
    void singleRelinkForwardsToCoreWithOptionalTarget() {
        requirementClient.withRequirements(StubCoreRequirementClient.reqView(REQ_ID, PROJECT_ID, 1));
        login("ADMIN");

        RequirementReanchorView view = controller.reanchor(REQ_ID, DOC_ID).getData();

        long[] call = requirementClient.lastReanchor();
        assertEquals(REQ_ID, call[0], "forward the requirement id unchanged");
        assertEquals(DOC_ID, call[1], "forward the explicit target document");
        assertEquals("REANCHORED", view.status());

        controller.reanchor(REQ_ID, null);
        assertEquals(-1L, requirementClient.lastReanchor()[1],
                "no target means the core service searches the project itself");
    }

    @Test
    void batchRelinkForwardsProjectAndReturnsOpenCounts() {
        requirementClient.withSweepOutcome(new RequirementAnchorSweepView(10, 8, 1, 1, List.of()));
        login("ADMIN");

        RequirementAnchorSweepView view = controller.reanchorProject(PROJECT_ID, null).getData();

        assertEquals(PROJECT_ID, requirementClient.lastSweep()[0], "forward the project id unchanged");
        assertEquals(10, view.total(), "totals pass through untouched");
        assertEquals(8, view.reanchored());
        assertEquals(1, view.notFound());
    }

    @Test
    void nonLeadMembersAreRefusedBeforeAnyCoreCall() {
        requirementClient.withRequirements(StubCoreRequirementClient.reqView(REQ_ID, PROJECT_ID, 1));
        projectClient.memberRoleResult(0);
        login("TESTER");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.reanchor(REQ_ID, DOC_ID));
        assertEquals(BizErrorCode.FORBIDDEN, ex.getCode());
        assertNull(requirementClient.lastReanchor(), "refused before any core call");
    }
}
