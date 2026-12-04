package com.sixbean.testpike.core.project.api.controller;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.project.api.dto.AccessCheckRequest;
import com.sixbean.testpike.core.project.domain.service.EnvHealthService;
import com.sixbean.testpike.core.project.domain.service.MemberService;
import com.sixbean.testpike.core.project.domain.service.ProjectAccessService;
import com.sixbean.testpike.core.project.domain.service.ProjectEnvService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.project.domain.service.ProjectTemplateService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * The access-check door accepts only MEMBER and OWNER as the required role.
 * Any other submitted value must be refused with a stable message key and the
 * offending value as a parameter, so the caller renders the sentence in its own
 * language while the backend wording stays the fallback.
 */
class ProjectAccessCheckRefusalKeysTest {

    private final ProjectInternalController controller = new ProjectInternalController(
            mock(ProjectService.class),
            mock(ProjectEnvService.class),
            mock(MemberService.class),
            mock(ProjectAccessService.class),
            mock(EnvHealthService.class),
            mock(ProjectTemplateService.class));

    @Test
    void unsupportedRequiredRoleCarriesStableKeyWithSubmittedValue() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.accessCheck(new AccessCheckRequest(7L, 9L, "GUEST")));

        assertEquals("project.member.required_role_unsupported", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"GUEST"}, refusal.getParams());
    }
}
