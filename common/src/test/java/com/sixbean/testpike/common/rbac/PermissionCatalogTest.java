package com.sixbean.testpike.common.rbac;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


class PermissionCatalogTest {

 /** Key format: perm:{domain}:{action} or two-segment-resource forms
 * perm:{domain}:{resource}:{action} (appauto key family, frozen shape) and the
 * four-segment cluster candidate family perm:cluster:release:candidate:{action}
 * (key names frozen verbatim by the AF ruling doc). */
    private static final Pattern KEY_PATTERN =
            Pattern.compile("^perm:[a-z]+:[a-z][a-z0-9-]*(:[a-z][a-z0-9-]*){0,2}$");

    @Test
    void catalogCoversAllFunctionPointsWithV11() {
        assertEquals(214, PermissionCatalog.values().length,
                "permission catalog size drifted from the frozen key baseline "
                        + "(147 baseline plus appauto/mock/aichat/asset-pool/dead-letter/judge/"
                        + "session/document/cluster/engine/platform key families; any add or "
                        + "remove is a contract break)");        assertTrue(PermissionCatalog.exists("perm:mock:read"),
                "interface-simulation read key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:mock:write"),
                "interface-simulation write key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:mock:publish"),
                "interface-simulation publish key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:mock:traffic"),
                "interface-simulation traffic key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:aichat:use"),
                "online AI chat gate key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:aichat:project-memory"),
                "project memory ledger key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:advisor:run"),
                "upgrade advisor gate key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:perf:view"),
                "mobile performance view key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:explore:run"),
                "app exploration run key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:watch:takeover"),
                "device takeover run key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:reservation:view"),
                "device reservation view key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:reservation:create"),
                "device reservation create/return/cancel keys must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:reservation:approve"),
                "device reservation approve key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:cluster:install:run"),
                "cluster enrollment token issue key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:comment:use"),
                "comment attachment key perm:comment:use must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:engine:view"),
                "engine catalog read key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:engine:manage"),
                "engine catalog manage key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:platform:view"),
                "platform catalog read key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:platform:manage"),
                "platform catalog manage key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:device:view"),
                "device view key must be registered in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:device:manage"),
                "device manage key must be registered in the catalog");
        assertTrue(PermissionCatalog.exists("perm:session:capture"),
                "session capture key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:session:read"),
                "session ledger read key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:session:manage"),
                "session disable/renew/delete keys must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:session:verify"),
                "session replay verify key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:session:consume"),
                "session consume key must exist in the catalog");
        assertTrue(PermissionCatalog.exists("perm:session:exempt"),
                "captcha exemption key must exist in the catalog");
    }

    @Test
    void appAutoFamilyKeysFollowThreeSegmentFormat() {
        for (PermissionCatalog p : PermissionCatalog.values()) {
            if (!p.key().startsWith("perm:appauto:")) {
                continue;
            }
            String[] seg = p.key().split(":");
            assertTrue(seg.length == 3 || seg.length == 4,
                    "appauto keys must use the two/three-segment format: " + p.key());
            assertEquals("appauto", seg[1], "domain token must equal PermissionDomain.APPAUTO: " + p.key());
            assertEquals(PermissionDomain.APPAUTO, p.domain(), "domain grouping must be APPAUTO: " + p.key());
            assertNotNull(p.family(), "action family missing: " + p.key());
        }
        assertTrue(PermissionCatalog.exists("perm:appauto:record"),
                "record-to-flow run key must be in the catalog");
        assertTrue(PermissionCatalog.exists("perm:appauto:wxmock:run"),
                "miniprogram mock assist key must be in the catalog (three-segment resource:action form)");
    }

    @Test
    void keysWellFormedAndUnique() {
        Set<String> seen = new HashSet<>();
        for (PermissionCatalog p : PermissionCatalog.values()) {
            assertTrue(KEY_PATTERN.matcher(p.key()).matches(),
                    "key format must be perm:{domain}:{action}, actual=" + p.key());
            assertTrue(seen.add(p.key()), "duplicate permission key: " + p.key());
            assertNotNull(p.label(), "display label missing: " + p.key());
            assertNotNull(p.functionId(), "function id missing: " + p.key());
            assertNotNull(p.domain(), "domain grouping missing: " + p.key());
            assertNotNull(p.family(), "action family missing: " + p.key());
        }
    }

    @Test
    void functionIdsUnique() {
        Set<String> ids = new HashSet<>();
        for (PermissionCatalog p : PermissionCatalog.values()) {
            assertTrue(ids.add(p.functionId()), "duplicate function id mapping: " + p.functionId());
        }
        assertEquals(PermissionCatalog.values().length, ids.size());
    }

    @Test
    void groupedByDomainMatchesEnumDomains() {
        Map<PermissionDomain, List<PermissionCatalog>> grouped = PermissionCatalog.groupedByDomain();
        assertEquals(PermissionDomain.values().length, grouped.size(),
                "domain grouping tree must cover every PermissionDomain enum value");
        int total = grouped.values().stream().mapToInt(List::size).sum();
        assertEquals(PermissionCatalog.values().length, total, "union of all groups must equal the full catalog (no gaps, no duplicates)");
        assertTrue(grouped.keySet().stream().allMatch(d -> !grouped.get(d).isEmpty()),
                "empty domain grouping is not allowed");
    }

    @Test
    void skillApproveKeyAnchoredToTcK12_01() {
        PermissionCatalog p = PermissionCatalog.fromKey("perm:skill:approve");
        assertNotNull(p, "dependency anchor key perm:skill:approve must exist in the catalog");
        assertEquals("S2", p.functionId());
        assertEquals(PermActionFamily.APPROVE, p.family());
        assertTrue(PermissionCatalog.exists("perm:skill:approve"));
        assertTrue(!PermissionCatalog.exists("perm:not:exist"), "exists() must be false for an unknown key");
        assertTrue(!PermissionCatalog.exists(null));
    }

    @Test
    void allKeysViewIsCatalogOrderSnapshot() {
        List<String> keys = PermissionCatalog.allKeys();
        assertEquals(PermissionCatalog.values().length, keys.size());
        assertEquals(new HashSet<>(keys).size(), keys.size(), "allKeys must not contain duplicates");
        assertTrue(keys.contains("perm:skill:approve"));
    }

    /** Capability-axis keys for the assign / review actions. The project guard
     * refuses a granted account when these keys are absent from the catalog,
     * because the grant surface and the guard surface then disagree; registering
     * them in the single source keeps an administrator able to grant exactly the
     * capability the two doors check. */
    @Test
    void capabilityAxisKeysForAssignAndReviewAreInCatalog() {
        PermissionCatalog assign = PermissionCatalog.fromKey("perm:case:case-assign");
        assertNotNull(assign, "perm:case:case-assign must be registered in the catalog");
        assertEquals(PermissionDomain.CASE, assign.domain(), "assign key belongs to the CASE domain");
        assertEquals(PermActionFamily.APPROVE, assign.family(),
                "assign key stays APPROVE so the built-in role crowd matches the project-manager-or-above gate");

        PermissionCatalog review = PermissionCatalog.fromKey("perm:review:case-review");
        assertNotNull(review, "perm:review:case-review must be registered in the catalog");
        assertEquals(PermissionDomain.REVIEW, review.domain(), "review key belongs to the REVIEW domain");
        assertEquals(PermActionFamily.APPROVE, review.family(),
                "review decision key stays APPROVE (the decision itself is the approval)");

        assertTrue(RoleTemplate.ADMIN.baselineKeys().contains(assign.key()), "admin baseline carries the assign key");
        assertTrue(RoleTemplate.ADMIN.baselineKeys().contains(review.key()), "admin baseline carries the review key");
        assertTrue(!RoleTemplate.DEVELOPER.baselineKeys().contains(assign.key()),
                "developer baseline stays read-only (no assign capability by default)");
        assertTrue(!RoleTemplate.TESTER.baselineKeys().contains(review.key()),
                "tester baseline keeps today's crowd: assignment to self is the fallback lane, not a blanket review door");
    }
}
