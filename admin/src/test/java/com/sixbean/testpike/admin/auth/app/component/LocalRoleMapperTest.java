package com.sixbean.testpike.admin.auth.app.component;

import com.sixbean.testpike.admin.auth.app.component.LocalRoleMapper;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;


import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class LocalRoleMapperTest {

    @Test
    void fourPredefinedRolesMapCorrectly() {
        assertEquals(List.of("TESTER"), LocalRoleMapper.toRoleNames(1), "1=Tester -> TESTER");
        assertEquals(List.of("TEST_LEAD"), LocalRoleMapper.toRoleNames(2), "2=Test lead -> TEST_LEAD");
        assertEquals(List.of("DEVELOPER"), LocalRoleMapper.toRoleNames(3), "3=Developer -> DEVELOPER");
        assertEquals(List.of("ADMIN"), LocalRoleMapper.toRoleNames(4), "4=System admin -> ADMIN");
    }

    @Test
    void mappingMatchesProjectAccessGuardRoleConstants() {
        assertTrue(LocalRoleMapper.toRoleNames(4).contains(ProjectAccessGuard.ROLE_ADMIN));
        assertTrue(LocalRoleMapper.toRoleNames(2).contains(ProjectAccessGuard.ROLE_TEST_LEAD));
    }

    @Test
    void unknownRoleYieldsEmptyList_forRbacCustomRoles() {
        assertEquals(List.of(), LocalRoleMapper.toRoleNames(0));
        assertEquals(List.of(), LocalRoleMapper.toRoleNames(5));
    }
}
