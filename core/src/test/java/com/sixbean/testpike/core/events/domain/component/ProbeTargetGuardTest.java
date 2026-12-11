package com.sixbean.testpike.core.events.domain.component;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProbeTargetGuardTest {

    @Test
    void refusesCloudMetadataEndpoints() {
        assertNotNull(ProbeTargetGuard.refusalFor(
                URI.create("http://169.254.169.254/latest/meta-data/")));
        assertNotNull(ProbeTargetGuard.refusalFor(
                URI.create("http://metadata.google.internal/computeMetadata/v1/")));
    }

    @Test
    void refusesLinkLocalLiterals() {
        assertNotNull(ProbeTargetGuard.refusalFor(URI.create("http://169.254.10.20:8080/health")));
        assertNotNull(ProbeTargetGuard.refusalFor(URI.create("http://[fe80::1]/health")));
    }

    @Test
    void allowsInternalAndPublicTargets() {
        assertNull(ProbeTargetGuard.refusalFor(URI.create("http://10.20.30.40:8080/health")));
        assertNull(ProbeTargetGuard.refusalFor(URI.create("https://staging.example.test/login")));
        assertNull(ProbeTargetGuard.refusalFor(URI.create("http://localhost:3000/")));
    }

    @Test
    void refusesNonHttpSchemesAndBlankHosts() {
        assertNotNull(ProbeTargetGuard.refusalFor(URI.create("ftp://example.test/x")));
        assertNotNull(ProbeTargetGuard.refusalFor(URI.create("file:///etc/passwd")));
    }
}
