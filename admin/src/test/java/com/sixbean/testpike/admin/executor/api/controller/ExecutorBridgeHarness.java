package com.sixbean.testpike.admin.executor.api.controller;

import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.executor.infrastructure.remote.client.CoreExecClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;

import static org.mockito.Mockito.mock;

/**
 * Shared mock assembly for the executor bridge contract tests.
 *
 * <p>Every bridge read face (evidence, snapshots, assertion-kill-rate) is
 * verified against the same wiring: one core client stub, one access guard
 * stub and the controller under test. Keeping the assembly here means a
 * constructor signature change touches one file instead of three copies
 * (single-source rule for shared test logic).
 */
final class ExecutorBridgeHarness {

    private final CoreExecClient coreExecClient;
    private final ProjectAccessGuard guard;
    private final ExecutorController controller;

    private ExecutorBridgeHarness() {
        this.coreExecClient = mock(CoreExecClient.class);
        this.guard = mock(ProjectAccessGuard.class);
        this.controller = new ExecutorController(coreExecClient, guard);
    }

    static ExecutorBridgeHarness create() {
        return new ExecutorBridgeHarness();
    }

    CoreExecClient coreExecClient() {
        return coreExecClient;
    }

    ProjectAccessGuard guard() {
        return guard;
    }

    ExecutorController controller() {
        return controller;
    }

    /** Clears the per-thread user holder so cases never leak identity. */
    static void clearUser() {
        UserContext.clear();
    }
}
