package com.sixbean.testpike.admin.webelement.api.controller;

import com.sixbean.testpike.admin.auth.app.component.LoggedUserFixture;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.webelement.infrastructure.remote.client.CoreWebElementClient;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import static org.mockito.Mockito.mock;

/**
 * Shared scaffold of the page-element bridge contracts: one mocked core client
 * and one mocked manage gate wired into the controller under test, plus the
 * per-test user reset the bridge doors rely on. The bridge tests differ in the
 * behaviour they pin, not in this wiring, so it is built and torn down here
 * once instead of being retyped in every class.
 */
final class WebElementBridgeScaffold implements AfterEachCallback {

    final CoreWebElementClient client = mock(CoreWebElementClient.class);

    final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);

    final WebElementController controller = new WebElementController(client, guard);

    @Override
    public void afterEach(ExtensionContext context) {
        LoggedUserFixture.logout();
    }
}
