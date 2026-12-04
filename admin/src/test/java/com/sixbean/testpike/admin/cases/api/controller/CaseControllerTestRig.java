package com.sixbean.testpike.admin.cases.api.controller;

import com.sixbean.testpike.admin.auth.infrastructure.remote.client.ConfigValueClient;
import com.sixbean.testpike.admin.cases.infrastructure.remote.client.CoreCaseClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.rbac.infrastructure.remote.client.CoreRoleClient;
import com.sixbean.testpike.admin.requirement.infrastructure.remote.client.CoreRequirementClient;
import com.sixbean.testpike.admin.tags.infrastructure.remote.client.CoreTagClient;
import com.sixbean.testpike.common.idempotent.IdempotentGuard;

import static org.mockito.Mockito.mock;

/**
 * Single source for the controller-level test doubles of the case domain:
 * the mock set and the controller wiring stay identical across every sibling
 * test class, so a constructor change lands in one place only.
 */
final class CaseControllerTestRig {

    final CoreCaseClient coreCaseClient = mock(CoreCaseClient.class);
    final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    final ConfigValueClient configValues = mock(ConfigValueClient.class);
    final CoreRoleClient coreRoleClient = mock(CoreRoleClient.class);
    final CoreTagClient coreTagClient = mock(CoreTagClient.class);
    final CoreRequirementClient coreRequirementClient = mock(CoreRequirementClient.class);
    final IdempotentGuard idempotentGuard = mock(IdempotentGuard.class);

    final CaseController controller = new CaseController(coreCaseClient, guard, coreRoleClient,
            coreTagClient, coreRequirementClient, idempotentGuard, configValues);
}
