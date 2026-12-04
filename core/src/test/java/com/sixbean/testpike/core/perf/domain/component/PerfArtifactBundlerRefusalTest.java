package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.executor.domain.component.ArtifactStorage;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A compile artifact that never reached object storage must be refused with the
 * stable message key plus the bundle name and the storage error, so the perf
 * workbench can render the sentence in the reader's language while the Chinese
 * text stays the fallback.
 */
class PerfArtifactBundlerRefusalTest {

    private static final long PROJECT = 3003L;
    private static final String BUNDLE = "scenario-alpha";

    private final ArtifactStorage artifactStorage = mock(ArtifactStorage.class);
    private final PerfArtifactBundler bundler = new PerfArtifactBundler(artifactStorage);

    @Test
    void storageWriteFailureCarriesStableKeyWithBundleAndReason() {
        when(artifactStorage.buildProjectObjectKey(anyLong(), anyString(), anyString()))
                .thenReturn("3003/perf-artifact/202612/abc-scenario-alpha.zip");
        doThrow(new IllegalStateException("bucket unreachable"))
                .when(artifactStorage).putBytesForProject(anyLong(), anyString(), any(), anyString());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> bundler.bundleEntries(PROJECT, BUNDLE, Map.of("manifest.json", new byte[]{1})));

        assertEquals("perf.artifact.storage_write_failed", refusal.getMessageKey());
        assertArrayEquals(new Object[]{BUNDLE, "bucket unreachable"}, refusal.getParams());
    }
}
