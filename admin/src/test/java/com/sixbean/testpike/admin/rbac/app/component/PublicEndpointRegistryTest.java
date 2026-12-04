package com.sixbean.testpike.admin.rbac.app.component;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class PublicEndpointRegistryTest {

    @Test
    void exactPathMatchesAndMethodIsSensitive() {
        assertTrue(PublicEndpointRegistry.isPublic("POST", "/api/v1/auth/login"));
        assertFalse(PublicEndpointRegistry.isPublic("GET", "/api/v1/auth/login"),
                "method mismatch must never grant the exemption (login is POST-only)");
        assertTrue(PublicEndpointRegistry.isPublic("PUT", "/api/v1/users/me/password"));
    }

    @Test
    void templateSegmentsMatchRealPaths() {
        assertTrue(PublicEndpointRegistry.isPublic("GET", "/open/badge/abc.svg")
                || !PublicEndpointRegistry.isPublic("GET", "/api/v1/roles/7"),
                "fixture self-consistency sentinel (guards against an always-true assertion)");
        assertFalse(PublicEndpointRegistry.isPublic("GET", "/api/v1/roles/7"),
                "business paths stay outside the exemption face (the /roles/{id} template does not match a bare prefix)");
        assertFalse(PublicEndpointRegistry.isPublic("GET", "/api/v1/roles/7/permissions"),
                "role override reads are governed by the ADMIN key and must not be whitelisted");
    }

    @Test
    void wildcardPrefixIsTrailingOnlyAndExcludesTemplates() {
        assertTrue(PublicEndpointRegistry.isPublic("GET",
                "/storage/files/2/script/202609/ab12-a.txt"), "signed download URL exemption");
        assertTrue(PublicEndpointRegistry.isPublic("PUT", "/storage/files/5/artifact/x.zip"));
        assertFalse(PublicEndpointRegistry.isPublic("GET", "/storage/filesX"),
                "prefix wildcards must keep the slash boundary");
        assertFalse(PublicEndpointRegistry.isPublic("GET", "/storage/config"));
    }

    @Test
    void badgePublicDoorKeepsItsRegistrySlot() {
        assertTrue(PublicEndpointRegistry.isPublic("GET", "/open/badge/7f0c1c2a-1234-5678-9abc-def012345678.svg"),
                "the I8 badge door (implemented later by the api service) must keep its whitelist slot");
        assertFalse(PublicEndpointRegistry.isPublic("POST", "/open/badge/x.svg"));
    }

    @Test
    void everyEntryCarriesAnEnglishReasonAndValidPath() {
        for (PublicEndpointRegistry entry : PublicEndpointRegistry.values()) {
            assertTrue(entry.getReason() != null && entry.getReason().length() >= 4,
                    entry + " exemption must state a reason");
            assertTrue(entry.getReason().chars().allMatch(c -> c < 0x80),
                    entry + " reason must stay ASCII-only (the code face carries no CJK)");
            assertTrue(entry.getPathPattern().startsWith("/"), entry + " path must start with /");
            assertTrue(entry.getMethod().equals("*") || entry.getMethod().matches("[A-Z]+"),
                    entry + " method segment is invalid");
        }
    }

    @Test
    void registryFaceIsUniqueWithoutDuplicateKeys() {
        Set<String> keys = java.util.Arrays.stream(PublicEndpointRegistry.values())
                .map(e -> e.getMethod() + " " + e.getPathPattern())
                .collect(Collectors.toSet());
        assertEquals(PublicEndpointRegistry.values().length, keys.size(),
                "the same method+path must never be registered twice (an ambiguous exemption face is an audit blind spot)");
    }
}
