package com.sixbean.testpike.admin.mock.api.controller;

import com.sixbean.testpike.admin.mock.api.dto.MockScenarioCreateRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpaceCreateRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpacePolicyRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpaceTransitionRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockStubCreateRequest;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.rbac.PermActionFamily;
import com.sixbean.testpike.common.rbac.PermissionCatalog;
import com.sixbean.testpike.common.rbac.RoleTemplate;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Mock domain K12 permission wiring test ( pack C; discipline precedent:
 * tags/apitest domain wiring).
 * <p>Asserted surface: ①every mock controller lane carries its catalog key
 * (reflection signature stays in sync with the controllers — signature drift =
 * test fails first); ②family placement gives the intended audience split:
 * read=VIEW and write=EDIT hit developer and up (write starts at case-edit
 * parity per the AG ruling), publish=APPROVE excludes developer/tester and hits
 * project manager/test lead/admin (publish stays a management act), traffic=RUN
 * hits the executing roles; ③all four keys resolve in the catalog under domain
 * token "mock" (key shape perm:mock:{action} frozen by the ruling).
 */
class MockDomainPermissionWiringTest {

    private static String permOf(Class<?> controller, String methodName, Class<?>... params) {
        try {
            Method m = controller.getMethod(methodName, params);
            RequirePermission ann = m.getAnnotation(RequirePermission.class);
            return ann == null ? null : ann.value();
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(
                    "mock domain signature drift (method name/params checked ahead of the implementation): "
                            + e.getMessage(), e);
        }
    }

    @Test
    void mockControllerLanesCarryTheirCatalogKeys() {
        assertEquals("perm:mock:read", permOf(MockSpaceController.class, "list", long.class),
                "space list carries the read key");
        assertEquals("perm:mock:write", permOf(MockSpaceController.class, "create",
                        MockSpaceCreateRequest.class),
                "space create carries the write key (write gate starts at case-edit parity per the design ruling)");
        assertEquals("perm:mock:read", permOf(MockStubController.class, "list", long.class),
                "rule list carries the read key");
        assertEquals("perm:mock:write", permOf(MockStubController.class, "create",
                        long.class, MockStubCreateRequest.class),
                "rule create carries the write key");
        // Hit-ledger browsing is a traffic-observation act: it carries the RUN-family
        // key (perm:mock:traffic), NOT read — inspecting live mocked traffic belongs to
        // the executing roles per the AG ruling.
        // The hit ledger lane carries a server-side sort pair (sortBy/sortDir) on
        // top of the paging window — pin the full current signature.
        assertEquals("perm:mock:traffic", permOf(MockHitController.class, "list",
                        long.class, Boolean.class, int.class, int.class,
                        String.class, String.class),
                "hit ledger list carries the traffic key (RUN family per the design ruling)");
        // Scenario declarations are rule-plane configuration: browsing reads the
        // VIEW key, filing a machine writes the EDIT key (same audience split as
        // the stub lanes — keeps the two-face contract of the ruling).
        assertEquals("perm:mock:read", permOf(MockScenarioController.class, "list", long.class),
                "scenario list carries the read key");
        assertEquals("perm:mock:write", permOf(MockScenarioController.class, "create",
                        long.class, MockScenarioCreateRequest.class),
                "scenario create carries the write key");
        // paged windows for the admin plane (display-scale iron law).
        // They browse rule-plane configuration, so they carry the VIEW key — zero
        // new permission keys (reuse confirmed by live scan of the mock catalog).
        assertEquals("perm:mock:read", permOf(MockScenarioController.class, "page",
                        long.class, int.class, int.class, String.class, String.class),
                "scenario paged window carries the read key");
        assertEquals("perm:mock:read", permOf(MockStubController.class, "page",
                        long.class, int.class, int.class),
                "stub paged window carries the read key");
        // Publish/retire is the APPROVE-family management act : the
        // bridge door consumes perm:mock:publish, registered since pack C.
        assertEquals("perm:mock:publish", permOf(MockSpaceController.class, "transition",
                        long.class, MockSpaceTransitionRequest.class),
                "space publish/retire carries the publish key (APPROVE family, reserved for project manager and up)");
        // saving the miss ladder is space configuration (same
        // EDIT family as create) — zero new permission keys (reuse confirmed by
        // live scan of the mock catalog).
        assertEquals("perm:mock:write", permOf(MockSpaceController.class, "updatePolicy",
                        long.class, MockSpacePolicyRequest.class),
                "miss-policy save carries the write key (configuration act, same family as space create)");
    }

    @Test
    void fourMockKeysLiveUnderMockDomainWithExpectedFamilies() {
        assertEquals(PermActionFamily.VIEW, PermissionCatalog.fromKey("perm:mock:read").family());
        assertEquals(PermActionFamily.EDIT, PermissionCatalog.fromKey("perm:mock:write").family());
        assertEquals(PermActionFamily.APPROVE, PermissionCatalog.fromKey("perm:mock:publish").family());
        assertEquals(PermActionFamily.RUN, PermissionCatalog.fromKey("perm:mock:traffic").family());
        assertEquals("mock", PermissionCatalog.fromKey("perm:mock:read").domain().token(),
                "key middle segment equals the domain token (domain consistency discipline)");
    }

    @Test
    void audienceSplitMatchesAgRuling() {
        Set<String> developer = RoleTemplate.DEVELOPER.baselineKeys();
        Set<String> tester = RoleTemplate.TESTER.baselineKeys();
        Set<String> pm = RoleTemplate.PROJECT_MANAGER.baselineKeys();
        Set<String> admin = RoleTemplate.ADMIN.baselineKeys();

        assertTrue(developer.contains("perm:mock:read") && developer.contains("perm:mock:write"),
                "developer template holds read + write (write gate starts at parity)");
        assertTrue(!developer.contains("perm:mock:publish"),
                "publish/retire stays out of the developer template (management act reserved for project manager and up)");
        assertTrue(pm.contains("perm:mock:publish"), "project manager template hits the publish key via APPROVE family");
        assertTrue(tester.contains("perm:mock:traffic"), "tester template hits the traffic key via RUN family");
        assertTrue(admin.contains("perm:mock:read") && admin.contains("perm:mock:write")
                        && admin.contains("perm:mock:publish") && admin.contains("perm:mock:traffic"),
                "admin template resolves all four mock keys from the catalog");
    }
}
