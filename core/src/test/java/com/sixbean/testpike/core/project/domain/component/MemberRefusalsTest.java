package com.sixbean.testpike.core.project.domain.component;

import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;

/**
 * Key-anchor contract for the project member refusals: the last-owner guard, a
 * member write against a missing project and an unsupported role value each
 * carry a stable dictionary key plus the offending values, while the English
 * fallback sentence still names them.
 */
class MemberRefusalsTest {

    @Test
    void lastOwnerRequiredCarriesTheKey() {
        assertKey(MemberRefusals.lastOwnerRequired(), "project.member.last_owner_required");
    }

    @Test
    void projectMissingCarriesTheProjectId() {
        assertKey(MemberRefusals.projectMissing(42L), "project.member.project_missing", "42");
    }

    @Test
    void roleInvalidCarriesTheSubmittedRole() {
        assertKey(MemberRefusals.roleInvalid(9), "project.member.role_invalid", "9");
    }
}
