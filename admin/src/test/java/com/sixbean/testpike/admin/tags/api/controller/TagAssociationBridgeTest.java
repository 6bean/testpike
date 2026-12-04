package com.sixbean.testpike.admin.tags.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.rbac.app.component.PublicEndpointRegistry;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.admin.tags.api.dto.ComplianceFrameworkBucketView;
import com.sixbean.testpike.admin.tags.api.dto.ComplianceFrameworkCoverageView;
import com.sixbean.testpike.admin.tags.api.dto.TagLinkRequest;
import com.sixbean.testpike.admin.tags.api.dto.TagView;
import com.sixbean.testpike.admin.tags.infrastructure.remote.client.CoreTagClient;
import com.sixbean.testpike.common.clientobject.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Bridge contract for the tag association surfaces exposed by the tags domain:
 * the compliance vocabulary read plus the requirement-point and evaluation-set
 * tag links. Each case pins one of the three contracts the bridge must keep:
 * per-field mirroring, untouched pass-through, and the project guard on the
 * caller-declared project.
 */
class TagAssociationBridgeTest {

    private static final String PERM_KEY = "perm:detail:case-tag";

    private final CoreTagClient coreClient = mock(CoreTagClient.class);
    private final ProjectAccessGuard guard = mock(ProjectAccessGuard.class);
    private final TagController controller = new TagController(coreClient, guard);

    private CurrentUser caller;

    @BeforeEach
    void bindCaller() {
        caller = new CurrentUser(41L, "tester", "Tester", "D", List.of("TESTER"),
                System.currentTimeMillis() + 3_600_000L, null);
        UserContext.set(caller);
    }

    @AfterEach
    void clearCaller() {
        UserContext.clear();
    }

    private static TagView tag(long id, long projectId, String name, int type, long caseCount) {
        return new TagView(id, projectId, name, type, caseCount);
    }

    @Test
    void complianceVocabularyPassesThroughWithEveryFieldMirrored() {
        when(coreClient.listComplianceTags())
                .thenReturn(List.of(tag(7L, 0L, "Access control", 3, 12L)));

        Response<List<TagView>> resp = controller.listCompliance();

        assertEquals("0", resp.getCode());
        TagView row = resp.getData().get(0);
        assertEquals(7L, row.id());
        assertEquals(0L, row.projectId());
        assertEquals("Access control", row.name());
        assertEquals(3, row.type());
        assertEquals(12L, row.caseCount());
        verify(coreClient).listComplianceTags();
    }

    @Test
    void complianceCoverageMirrorsEveryFieldAndGuardsTheProject() {
        when(coreClient.complianceCoverage(11L)).thenReturn(new ComplianceFrameworkCoverageView(3L, 7L, 0.3d,
                List.of(new ComplianceFrameworkBucketView(70L, "owasp-llm", 3L))));

        Response<ComplianceFrameworkCoverageView> resp = controller.complianceCoverage(11L);

        assertEquals("0", resp.getCode());
        assertEquals(3L, resp.getData().taggedCases());
        assertEquals(7L, resp.getData().untaggedCases());
        assertEquals(0.3d, resp.getData().taggedRate());
        assertEquals(70L, resp.getData().entries().get(0).tagId());
        assertEquals("owasp-llm", resp.getData().entries().get(0).name());
        assertEquals(3L, resp.getData().entries().get(0).caseCount());
        verify(guard).assertCanView(caller, 11L);
        verify(coreClient).complianceCoverage(11L);
    }

    @Test
    void requirementTagReadGuardsTheDeclaredProjectAndForwardsTheId() {
        when(coreClient.requirementTags(501L)).thenReturn(List.of(tag(9L, 11L, "Regression", 1, 4L)));

        Response<List<TagView>> resp = controller.requirementTags(501L, 11L);

        assertEquals("0", resp.getCode());
        assertEquals(9L, resp.getData().get(0).id());
        verify(guard).assertCanView(caller, 11L);
        verify(coreClient).requirementTags(501L);
    }

    @Test
    void requirementTagWriteRequiresWriteAccessOnThePayloadProject() {
        when(coreClient.setRequirementTags(501L, 11L, List.of(9L, 7L)))
                .thenReturn(List.of(tag(9L, 11L, "Regression", 1, 4L), tag(7L, 0L, "Access control", 3, 12L)));

        Response<List<TagView>> resp =
                controller.setRequirementTags(501L, new TagLinkRequest(11L, List.of(9L, 7L)));

        assertEquals(2, resp.getData().size());
        verify(guard).assertCanWriteCase(caller, 11L);
        verify(coreClient).setRequirementTags(501L, 11L, List.of(9L, 7L));
    }

    @Test
    void evaluationSetTagReadCarriesNameVersionAndProjectWithoutInvention() {
        when(coreClient.evaluationSetTags("regression-set", 3, 11L))
                .thenReturn(List.of(tag(7L, 0L, "Access control", 3, 12L)));

        Response<List<TagView>> resp = controller.evaluationSetTags("regression-set", 3, 11L);

        assertEquals(7L, resp.getData().get(0).id());
        verify(guard).assertCanView(caller, 11L);
        verify(coreClient).evaluationSetTags("regression-set", 3, 11L);
    }

    @Test
    void evaluationSetTagWriteForwardsNameVersionAndTagSet() {
        when(coreClient.setEvaluationSetTags("regression-set", 3, 11L, List.of(7L)))
                .thenReturn(List.of(tag(7L, 0L, "Access control", 3, 12L)));

        controller.setEvaluationSetTags("regression-set", 3, new TagLinkRequest(11L, List.of(7L)));

        verify(guard).assertCanWriteCase(caller, 11L);
        verify(coreClient).setEvaluationSetTags("regression-set", 3, 11L, List.of(7L));
    }

    @Test
    void emptyTagSetReachesCoreAsAnExplicitClear() {
        when(coreClient.setEvaluationSetTags("regression-set", 3, 11L, List.of()))
                .thenReturn(List.of());

        Response<List<TagView>> resp =
                controller.setEvaluationSetTags("regression-set", 3, new TagLinkRequest(11L, List.of()));

        assertEquals(0, resp.getData().size());
        verify(coreClient).setEvaluationSetTags("regression-set", 3, 11L, List.of());
    }

    @Test
    void everyNewEndpointKeepsTheTagDomainPermKeyAndStaysNonPublic() throws Exception {
        assertEquals(PERM_KEY, permOf("listCompliance"));
        assertEquals(PERM_KEY, permOf("requirementTags", long.class, long.class));
        assertEquals(PERM_KEY, permOf("setRequirementTags", long.class, TagLinkRequest.class));
        assertEquals(PERM_KEY, permOf("evaluationSetTags", String.class, int.class, long.class));
        assertEquals(PERM_KEY, permOf("setEvaluationSetTags", String.class, int.class, TagLinkRequest.class));

        assertFalse(PublicEndpointRegistry.isPublic("GET", "/api/v1/tags/compliance"));
        assertFalse(PublicEndpointRegistry.isPublic("GET", "/api/v1/tags/requirements/501/tags"));
        assertFalse(PublicEndpointRegistry.isPublic("PUT", "/api/v1/tags/requirements/501/tags"));
        assertFalse(PublicEndpointRegistry.isPublic("GET", "/api/v1/tags/evaluation-sets/regression-set/3/tags"));
        assertFalse(PublicEndpointRegistry.isPublic("PUT", "/api/v1/tags/evaluation-sets/regression-set/3/tags"));
    }

    @Test
    void complianceReadDoesNotTouchAProjectGuard() {
        when(coreClient.listComplianceTags()).thenReturn(List.of());

        controller.listCompliance();

        verify(guard, never()).assertCanView(any(), anyLong());
        verify(guard, never()).assertCanWriteCase(any(), anyLong());
    }

    private static String permOf(String methodName, Class<?>... params) throws NoSuchMethodException {
        Method method = TagController.class.getMethod(methodName, params);
        RequirePermission annotation = method.getAnnotation(RequirePermission.class);
        return annotation == null ? null : annotation.value();
    }
}
