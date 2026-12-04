package com.sixbean.testpike.admin.project.app.component;

import com.sixbean.testpike.admin.project.api.dto.MemberRoleRequest;

import com.sixbean.testpike.admin.project.api.dto.MemberAddRequest;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.project.api.dto.CreateProjectRequest;
import com.sixbean.testpike.admin.project.api.dto.DeployInfoRequest;
import com.sixbean.testpike.admin.project.api.dto.DeployInfoView;
import com.sixbean.testpike.admin.project.api.dto.EnvRequest;
import com.sixbean.testpike.admin.project.api.dto.MemberView;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.project.api.dto.ProjectEnvView;
import com.sixbean.testpike.admin.project.api.dto.ProjectView;
import com.sixbean.testpike.admin.project.api.dto.UpdateProjectRequest;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.project.infrastructure.remote.client.CoreProjectClient;


import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


class ProjectAccessGuardTest {

    private final TestCoreProjectClient client = new TestCoreProjectClient();
    private final ProjectAccessGuard guard = new ProjectAccessGuard(client);

    
    private static final class TestCoreProjectClient implements CoreProjectClient {
        private volatile int memberRoleResult = 0;

        void memberRoleResult(int role) {
            this.memberRoleResult = role;
        }

        @Override
        public int memberRole(long projectId, long userId) {
            return memberRoleResult;
        }

        @Override
        public PageView<ProjectView> listProjects(boolean allVisible, String keyword, Integer status, int page, int size,
                                                  String sortBy, String sortDir) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public ProjectView getProject(long projectId) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public long createProject(CreateProjectRequest request) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public java.util.List<com.sixbean.testpike.admin.project.api.dto.ProjectTemplateView> listTemplates() {
            throw new UnsupportedOperationException("template reads are not exercised by this unit test");
        }

        @Override
        public com.sixbean.testpike.admin.project.api.dto.ProjectTemplateView getTemplate(long templateId) {
            throw new UnsupportedOperationException("template reads are not exercised by this unit test");
        }

        @Override
        public long createTemplate(com.sixbean.testpike.admin.project.api.dto.SaveProjectTemplateRequest request) {
            throw new UnsupportedOperationException("template writes are not exercised by this unit test");
        }

        @Override
        public com.sixbean.testpike.admin.project.api.dto.ProjectTemplateView updateTemplate(long templateId,
                com.sixbean.testpike.admin.project.api.dto.SaveProjectTemplateRequest request) {
            throw new UnsupportedOperationException("template writes are not exercised by this unit test");
        }

        @Override
        public void deleteTemplate(long templateId) {
            throw new UnsupportedOperationException("template deletion is not exercised by this unit test");
        }

        @Override
        public ProjectView updateProject(long projectId, UpdateProjectRequest request) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public ProjectView archiveProject(long projectId) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public PageView<ProjectView> listArchived(int page, int size) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public ProjectView restoreProject(long projectId) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public void purgeProject(long projectId, boolean force) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public List<ProjectEnvView> listEnvs(long projectId) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public long createEnv(long projectId, EnvRequest request) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public ProjectEnvView updateEnv(long projectId, long envId, EnvRequest request) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public void deleteEnv(long projectId, long envId) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public void deleteEnv(long projectId, long envId, boolean force) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public List<MemberView> listMembers(long projectId) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public void addMember(long projectId, MemberAddRequest request) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public void updateMemberRole(long projectId, long userId, MemberRoleRequest request) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public void removeMember(long projectId, long userId) {
            throw new UnsupportedOperationException("project reads and writes are not exercised by this unit test");
        }

        @Override
        public ProjectEnvView getEnvById(long envId) {
            throw new UnsupportedOperationException("environment reads are not exercised by this unit test");
        }

        @Override
        public com.sixbean.testpike.admin.project.api.dto.EnvHealthView getEnvHealth(long projectId, long envId) {
            throw new UnsupportedOperationException("environment health reads are not exercised by this unit test");
        }

        @Override
        public com.sixbean.testpike.admin.project.api.dto.EnvProbeView probeEnvHealth(long projectId, long envId) {
            throw new UnsupportedOperationException("environment health probes are not exercised by this unit test");
        }

        @Override
        public java.util.List<com.sixbean.testpike.admin.project.api.dto.EnvParamView> listEnvParams(
                long projectId, long envId) {
            throw new UnsupportedOperationException("environment parameter reads are not exercised by this unit test");
        }

        @Override
        public java.util.List<com.sixbean.testpike.admin.project.api.dto.EnvParamView> saveEnvParams(
                long projectId, long envId,
                com.sixbean.testpike.admin.project.api.dto.EnvParamsRequest request) {
            throw new UnsupportedOperationException("environment parameter saves are not exercised by this unit test");
        }

        @Override
        public java.util.List<com.sixbean.testpike.admin.project.api.dto.EnvConnectionView> listConnections(long projectId) {
            throw new UnsupportedOperationException("connection reads are not exercised by this unit test");
        }

        @Override
        public long createConnection(long projectId,
                com.sixbean.testpike.admin.project.api.dto.EnvConnectionRequest request) {
            throw new UnsupportedOperationException("connection creation is not exercised by this unit test");
        }

        @Override
        public com.sixbean.testpike.admin.project.api.dto.EnvConnectionView updateConnection(long projectId, long id,
                com.sixbean.testpike.admin.project.api.dto.EnvConnectionRequest request) {
            throw new UnsupportedOperationException("connection updates are not exercised by this unit test");
        }

        @Override
        public void deleteConnection(long projectId, long id) {
            throw new UnsupportedOperationException("connection deletion is not exercised by this unit test");
        }

        @Override
        public com.sixbean.testpike.admin.project.api.dto.ConnectivityTestView testConnection(long projectId, long id) {
            throw new UnsupportedOperationException("connectivity testing is not exercised by this unit test");
        }

        @Override
        public DeployInfoView recordDeploy(long envId, DeployInfoRequest request) {
            throw new UnsupportedOperationException("deploy recording is not exercised by this unit test");
        }

        @Override
        public DeployInfoView getDeployInfo(long envId) {
            throw new UnsupportedOperationException("deploy reads are not exercised by this unit test");
        }
    }

    private static CurrentUser user(String... roles) {
        return new CurrentUser(1L, "u", "U", "D", List.of(roles), System.currentTimeMillis() + 3600_000, null);
    }

    @Test
    void manageUsersAllowsSystemAdmin() {
        assertDoesNotThrow(() -> guard.assertCanManageUsers(user("ADMIN")), "system admin can manage users");
    }

    @Test
    void manageUsersRejectsTestLeadWith403() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanManageUsers(user("TEST_LEAD")), "test lead has no user-management right (PRD 4.6: system admin only)");
        assertEquals(40301, ex.getCode());
    }

    @Test
    void manageUsersRejectsTesterWith403() {
        assertThrows(ServiceException.class, () -> guard.assertCanManageUsers(user("TESTER")));
    }

    @Test
    void manageUsersRejectsDeveloperWith403() {
        assertThrows(ServiceException.class, () -> guard.assertCanManageUsers(user("DEVELOPER")), "developer role is read-only (TC-AUTH-03 semantics)");
    }

    @Test
    void isSystemManagerCoversAdminAndTestLead() {
        assertEquals(true, guard.isSystemManager(user("ADMIN")));
        assertEquals(true, guard.isSystemManager(user("TEST_LEAD")));
        assertEquals(false, guard.isSystemManager(user("TESTER")));
        assertEquals(false, guard.isSystemManager(user("DEVELOPER")));
    }


    @Test
    void reviewAllowsSystemAdminOnAnyCase() {
        client.memberRoleResult(0);
        assertDoesNotThrow(() -> guard.assertCanReview(user("ADMIN"), 1L, 99L),
                "system admin covers every project (PRD chapter 2)");
    }

    @Test
    void reviewAllowsProjectOwnerOnAnyCase() {
        client.memberRoleResult(2);
        assertDoesNotThrow(() -> guard.assertCanReview(user("TEST_LEAD"), 1L, null),
                "project owner can review any case (PRD 4.6 approval is assignee/owner only)");
    }

    @Test
    void reviewAllowsAssignee() {
        client.memberRoleResult(1);
        assertDoesNotThrow(() -> guard.assertCanReview(user("TESTER"), 1L, 1L),
                "the assignee (assignee_id=self) can review");
    }

    @Test
    void reviewRejectsNonAssigneeMemberWith403() {
        client.memberRoleResult(1);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanReview(user("TESTER"), 1L, 999L),
                "plain tester who is not the assignee is rejected 403 (TC-AUTH-01/TC-RVW-13)");
        assertEquals(40301, ex.getCode());
    }

    @Test
    void reviewRejectsPlainMemberWhenCaseUnassigned() {
        client.memberRoleResult(1);
        assertThrows(ServiceException.class, () -> guard.assertCanReview(user("TESTER"), 1L, null),
                "plain member cannot review when the case has no assignee");
    }

    @Test
    void reviewRejectsNonProjectMemberWith403() {
        client.memberRoleResult(0);
        assertThrows(ServiceException.class, () -> guard.assertCanReview(user("TESTER"), 1L, 1L),
                "non-member cannot review even when assigned (H1 isolation)");
    }

    @Test
    void reviewRejectsDeveloperWith403() {
        client.memberRoleResult(2);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanReview(user("DEVELOPER"), 1L, 1L),
                "developer role is read-only (TC-AUTH-03/TC-RVW-14)");
        assertEquals(40301, ex.getCode());
    }


    @Test
    void assignAllowsSystemAdmin() {
        client.memberRoleResult(0);
        assertDoesNotThrow(() -> guard.assertCanAssignCase(user("ADMIN"), 1L),
                "system admin can assign cases (PRD chapter 2 full rights)");
    }

    @Test
    void assignAllowsProjectOwner() {
        client.memberRoleResult(2);
        assertDoesNotThrow(() -> guard.assertCanAssignCase(user("TEST_LEAD"), 1L),
                "project owner can assign cases (PRD 4.6 case assignment)");
    }

    @Test
    void assignRejectsPlainMemberWith403() {
        client.memberRoleResult(1);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanAssignCase(user("TESTER"), 1L),
                "plain tester who is not the owner is rejected 403 (TC-ASN-11)");
        assertEquals(40301, ex.getCode());
    }

    @Test
    void assignRejectsDeveloperEvenAsOwnerWith403() {
        client.memberRoleResult(2);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanAssignCase(user("DEVELOPER"), 1L),
                "developer role is read-only (TC-ASN-12)");
        assertEquals(40301, ex.getCode());
    }

    @Test
    void assignRejectsNonProjectMemberWith403() {
        client.memberRoleResult(0);
        assertThrows(ServiceException.class, () -> guard.assertCanAssignCase(user("TESTER"), 1L),
                "non-member cannot assign cases (H1 isolation)");
    }


    @Test
    void requirementWriteAllowsSystemAdmin() {
        client.memberRoleResult(0);
        assertDoesNotThrow(() -> guard.assertCanWriteRequirement(user("ADMIN"), 1L),
                "system admin can manage requirement points (PRD chapter 2 full rights)");
    }

    @Test
    void requirementWriteAllowsProjectOwner() {
        client.memberRoleResult(2);
        assertDoesNotThrow(() -> guard.assertCanWriteRequirement(user("TEST_LEAD"), 1L),
                "project owner can create/edit/archive/delete requirement points (TC-REQ-13)");
    }

    @Test
    void requirementWriteRejectsPlainMemberWith403() {
        client.memberRoleResult(1);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanWriteRequirement(user("TESTER"), 1L),
                "plain tester who is not the owner is rejected 403 (TC-REQ-13/IT-REQ-10)");
        assertEquals(40301, ex.getCode());
    }

    @Test
    void requirementWriteRejectsDeveloperEvenAsOwnerWith403() {
        client.memberRoleResult(2);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanWriteRequirement(user("DEVELOPER"), 1L),
                "developer role is read-only and cannot manage requirement points");
        assertEquals(40301, ex.getCode());
    }

    @Test
    void requirementWriteRejectsNonProjectMemberWith403() {
        client.memberRoleResult(0);
        assertThrows(ServiceException.class, () -> guard.assertCanWriteRequirement(user("TESTER"), 1L),
                "non-member cannot manage requirement points (H1 isolation, TC-REQ-14)");
    }


    @Test
    void caseExportAllowsProjectMember() {
        client.memberRoleResult(1);
        assertDoesNotThrow(() -> guard.assertCanExportCase(user("TESTER"), 1L),
                "project members can export cases (TC-P2-02 in-project visibility)");
    }

    @Test
    void caseExportRejectsDeveloperWith403() {
        client.memberRoleResult(1);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.assertCanExportCase(user("DEVELOPER"), 1L),
                "developer role is read-only and cannot export cases (TC-AUTH-03 semantics)");
        assertEquals(40301, ex.getCode());
    }

    @Test
    void caseExportRejectsNonProjectMemberWith403() {
        client.memberRoleResult(0);
        assertThrows(ServiceException.class, () -> guard.assertCanExportCase(user("TESTER"), 1L),
                "non-member cannot export cases (H1 isolation)");
    }
}
