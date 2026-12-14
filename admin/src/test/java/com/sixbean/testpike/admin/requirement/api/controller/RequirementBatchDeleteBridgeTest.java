package com.sixbean.testpike.admin.requirement.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.cases.infrastructure.remote.client.StubCoreCaseClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.project.infrastructure.remote.client.StubCoreProjectClient;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementBatchDeleteFailureView;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementBatchDeleteRequest;
import com.sixbean.testpike.admin.requirement.api.dto.RequirementBatchDeleteView;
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
 * Batch delete bridge: the admin door forwards the selection to the core service
 * under the same domain write gate as the single delete, refuses an empty
 * selection before any core call, and hands per-item refusals back unchanged.
 */
class RequirementBatchDeleteBridgeTest {

    private static final long PROJECT_ID = 7L;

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
    void batchDeleteForwardsProjectAndSelectionAndKeepsPerItemFailures() {
        requirementClient.withBatchDeleteOutcome(new RequirementBatchDeleteView(
                List.of(11L, 12L),
                List.of(new RequirementBatchDeleteFailureView(13L, "point 13 belongs to another project",
                        "requirement.batchDelete.notInProject"))));
        login("ADMIN");

        RequirementBatchDeleteView view = controller
                .batchDelete(new RequirementBatchDeleteRequest(PROJECT_ID, List.of(11L, 12L, 13L), "cleanup"))
                .getData();

        assertEquals(PROJECT_ID, requirementClient.lastBatchDelete()[0], "forward the project scope unchanged");
        assertEquals(List.of(11L, 12L, 13L), requirementClient.lastBatchDeleteIds(),
                "forward every selected id in the requested order");
        assertEquals(List.of(11L, 12L), view.succeeded(), "deleted ids pass through untouched");
        assertEquals(1, view.failed().size(), "per-item refusals reach the page");
        assertEquals("requirement.batchDelete.notInProject", view.failed().get(0).messageKey(),
                "the refusal keeps its localization key");
    }

    @Test
    void emptySelectionIsRefusedBeforeAnyCoreCall() {
        login("ADMIN");

        ServiceException empty = assertThrows(ServiceException.class,
                () -> controller.batchDelete(new RequirementBatchDeleteRequest(PROJECT_ID, List.of(), null)));
        assertEquals(BizErrorCode.VALIDATION_ERROR, empty.getCode());
        assertEquals("admin.requirementBatchDeleteNeedsSelection", empty.getMessageKey(),
                "the page needs a stable key to render the hint");

        ServiceException missing = assertThrows(ServiceException.class,
                () -> controller.batchDelete(new RequirementBatchDeleteRequest(PROJECT_ID, null, null)));
        assertEquals("admin.requirementBatchDeleteNeedsSelection", missing.getMessageKey());
        assertNull(requirementClient.lastBatchDelete(), "no core call when the selection is empty");
    }

    @Test
    void nonLeadMembersAreRefusedBeforeAnyCoreCall() {
        projectClient.memberRoleResult(0);
        login("TESTER");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> controller.batchDelete(new RequirementBatchDeleteRequest(PROJECT_ID, List.of(11L), null)));
        assertEquals(BizErrorCode.FORBIDDEN, ex.getCode());
        assertNull(requirementClient.lastBatchDelete(), "refused before any core call");
    }

    /**
     * Requirement hand-off: the document row asks for the points adopted from its
     * own preview. The door forwards the project scope and the exact source
     * anchor, and hands the id list back untouched (the requirement list
     * rehydrates it through its id allow-list).
     */
    @Test
    void requirementIdsBySourceForwardsScopeAndReturnsTheAdoptedIds() {
        requirementClient.withRequirementIdsForSource(21L, 22L);
        login("ADMIN");

        List<Long> ids = controller.requirementIdsBySource(PROJECT_ID, "doc:42").getData();

        assertEquals(List.of(21L, 22L), ids, "the document's adopted points reach the page");
    }

    /** A document whose points were never adopted answers empty, not an error. */
    @Test
    void requirementIdsBySourceAnswersEmptyWhenNothingWasAdopted() {
        login("ADMIN");

        assertEquals(List.of(), controller.requirementIdsBySource(PROJECT_ID, "doc:99").getData(),
                "an empty answer is a real state the page explains, not a failure");
    }
}
