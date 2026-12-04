package com.sixbean.testpike.core.storage.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the storage configuration refusals: every sentence
 * the form can refuse with carries a stable dictionary key (so the interface
 * layer renders it in the user's language) plus the offending value as a
 * positional parameter, while the English sentence stays as the fallback and
 * still names that value and the repair entry.
 */
class StorageConfigRefusalsTest {

    private static void assertKey(ServiceException refusal, String expectedKey, String... params) {
        assertEquals(expectedKey, refusal.getMessageKey());
        Object[] actual = refusal.getParams() == null ? new Object[0] : refusal.getParams();
        assertEquals(params.length, actual.length);
        for (int i = 0; i < params.length; i++) {
            assertEquals(params[i], actual[i]);
            assertTrue(refusal.getMessage().contains(params[i]),
                    "fallback sentence must name the offending value: " + params[i]);
        }
        assertTrue(refusal.getMessage().contains("System settings > Configuration management"),
                "fallback sentence must quote the repair entry");
    }

    @Test
    void localRootMissingCarriesItsKey() {
        ServiceException refusal = StorageConfigRefusals.localRootMissing();
        assertKey(refusal, "storage.config.local_root_missing");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains(StorageConfigRefusals.KEY_LOCAL_ROOT));
    }

    @Test
    void ossParametersMissingNamesEveryMissingKey() {
        ServiceException refusal = StorageConfigRefusals.ossParametersMissing(
                "storage.oss.endpoint / storage.oss.bucket");
        assertKey(refusal, "storage.config.oss_parameters_missing",
                "storage.oss.endpoint / storage.oss.bucket");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void providerUnsupportedNamesTheValueAndTheAllowedSet() {
        assertKey(StorageConfigRefusals.providerUnsupported("minio", "aliyun-oss/local/s3"),
                "storage.config.provider_unsupported", "minio", "aliyun-oss/local/s3");
        assertEquals(BizErrorCode.VALIDATION_ERROR,
                StorageConfigRefusals.providerUnsupported("x", "local").getCode());
    }

    @Test
    void ttlNotIntegerNamesTheRawValue() {
        assertKey(StorageConfigRefusals.ttlNotInteger("2h"),
                "storage.config.ttl_not_integer", "2h");
        assertEquals(BizErrorCode.VALIDATION_ERROR, StorageConfigRefusals.ttlNotInteger("x").getCode());
    }

    @Test
    void ttlOutOfRangeNamesTheValueAndTheBounds() {
        assertKey(StorageConfigRefusals.ttlOutOfRange(20160L, 1L, 10080L),
                "storage.config.ttl_out_of_range", "20160", "1", "10080");
        assertEquals(BizErrorCode.VALIDATION_ERROR,
                StorageConfigRefusals.ttlOutOfRange(0L, 1L, 10080L).getCode());
    }
}
