package com.sixbean.testpike.core.perf.api.controller;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.executor.domain.component.ArtifactStorage;
import com.sixbean.testpike.core.executor.domain.component.ProjectStorageLookup;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Artifact download-grant refusals must carry the stable message key so the
 * caller sees the sentence in the reader's language; the backend sentence
 * stays the fallback for older clients.
 */
class PerfArtifactRefusalKeysTest {

    private final ProjectStorageLookup lookup = mock(ProjectStorageLookup.class);
    private final PerfArtifactInternalController controller =
            new PerfArtifactInternalController(mock(ArtifactStorage.class), lookup);

    @Test
    void blankObjectKeyCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.grantDownload(Map.of("objectKey", "   ")));

        assertEquals("perf.artifact.object_key_required", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void foreignObjectKeyCarriesStableKeyAndTheKeyAsParameter() {
        when(lookup.parsePerfArtifactProjectId("exec/screenshot/9.png")).thenReturn(OptionalLong.empty());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.grantDownload(Map.of("objectKey", "exec/screenshot/9.png")));

        assertEquals("perf.artifact.key_out_of_scope", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"exec/screenshot/9.png"}, refusal.getParams());
    }
}
