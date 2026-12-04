package com.sixbean.testpike.core.storage.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the storage connectivity probe refusals: each refusal carries its stable
 * dictionary key and the offending values as positional parameters, and the
 * English fallback still names them plus a literal repair entry.
 */
class StorageProbeRefusalsTest {

    @Test
    void providerUnsupportedCarriesValue() {
        assertKey(StorageProbeRefusals.providerUnsupported("hdfs"), "storage.probe.provider_unsupported", "hdfs");
        ServiceException refusal = StorageProbeRefusals.providerUnsupported("hdfs");
        assertTrue(refusal.getMessage().contains("hdfs"),
                "fallback sentence must name hdfs: " + refusal.getMessage());
    }

    @Test
    void providerRequiredCarriesAcceptedList() {
        assertKey(StorageProbeRefusals.providerRequired("local/s3"), "storage.probe.provider_required", "local/s3");
        ServiceException refusal = StorageProbeRefusals.providerRequired("local/s3");
        assertTrue(refusal.getMessage().contains("local/s3"),
                "fallback sentence must name local/s3: " + refusal.getMessage());
    }

    @Test
    void providerInvalidCarriesListAndRaw() {
        assertKey(StorageProbeRefusals.providerInvalid("local/s3", "hdfs"), "storage.probe.provider_invalid", "local/s3", "hdfs");
        ServiceException refusal = StorageProbeRefusals.providerInvalid("local/s3", "hdfs");
        assertTrue(refusal.getMessage().contains("local/s3"),
                "fallback sentence must name local/s3: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("hdfs"),
                "fallback sentence must name hdfs: " + refusal.getMessage());
    }

    @Test
    void localRootMissingNamesConfigKey() {
        ServiceException refusal = StorageProbeRefusals.localRootMissing();
        assertEquals("storage.probe.local_root_missing", refusal.getMessageKey());
        assertEquals(0, refusal.getParams() == null ? 0 : refusal.getParams().length);
        assertTrue(refusal.getMessage().contains("storage.local-root"),
                "fallback sentence must name storage.local-root: " + refusal.getMessage());
    }
}
