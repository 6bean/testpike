package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the storage backend door: every refusal must
 * carry its dictionary key, the positional values the locale sentence
 * interpolates, the business code that drives the http status, and a fallback
 * sentence that still names the offending input and the repair entry.
 */
class StorageBackendRefusalsTest {

    private static Object[] paramsOf(ServiceException e) {
        return e.getParams() == null ? new Object[0] : e.getParams();
    }

    @Test
    void credentialsCarriesKeyAndEnvNames() {
        ServiceException e = StorageBackendRefusals.credentials();
        assertEquals("executor.storage.credentials_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("S3_ACCESS_KEY"), "env key named: " + e.getMessage());
        assertTrue(e.getMessage().contains("S3_SECRET_KEY"), "env key named: " + e.getMessage());
        assertEquals(0, paramsOf(e).length);
    }

    @Test
    void uploadAndPresignFailuresCarryUpstreamParam() {
        ServiceException upload = StorageBackendRefusals.uploadFailed("Access Denied");
        assertEquals("executor.storage.upload_failed", upload.getMessageKey());
        assertArrayEquals(new String[]{"Access Denied"}, paramsOf(upload));
        assertTrue(upload.getMessage().contains("http://127.0.0.1:8333"),
                "example endpoint named: " + upload.getMessage());

        ServiceException put = StorageBackendRefusals.presignPutFailed("timeout");
        assertEquals("executor.storage.presign_put_failed", put.getMessageKey());
        assertArrayEquals(new String[]{"timeout"}, paramsOf(put));
        assertTrue(put.getMessage().contains(StorageBackendRefusals.SYSTEM_SETTINGS),
                "repair entry quoted: " + put.getMessage());

        ServiceException get = StorageBackendRefusals.presignGetFailed("timeout");
        assertEquals("executor.storage.presign_get_failed", get.getMessageKey());
        assertArrayEquals(new String[]{"timeout"}, paramsOf(get));
    }

    @Test
    void listFailedCarriesKeyAndUpstream() {
        ServiceException e = StorageBackendRefusals.listFailed("403 Forbidden");
        assertEquals("executor.storage.list_failed", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertArrayEquals(new String[]{"403 Forbidden"}, paramsOf(e));
    }

    @Test
    void bucketInitFailedCarriesBucketAndUpstream() {
        ServiceException e = StorageBackendRefusals.bucketInitFailed("tp-slot8", "connection refused");
        assertEquals("executor.storage.bucket_init_failed", e.getMessageKey());
        assertArrayEquals(new String[]{"tp-slot8", "connection refused"}, paramsOf(e));
        assertTrue(e.getMessage().contains("tp-slot8"), "bucket named: " + e.getMessage());
        assertTrue(e.getMessage().contains("S3_ENDPOINT"), "env key named: " + e.getMessage());
    }

    @Test
    void modeUnsupportedNamesTheModeAndChoices() {
        ServiceException e = StorageBackendRefusals.modeUnsupported(9);
        assertEquals("executor.storage.mode_unsupported", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertArrayEquals(new Object[]{9}, paramsOf(e));
        assertTrue(e.getMessage().contains("storage_mode=9"), "value named: " + e.getMessage());
    }

    @Test
    void providerInvalidNamesValueAndAllowedOptions() {
        ServiceException e = StorageBackendRefusals.providerInvalid("ftp", "aliyun-oss/local/s3");
        assertEquals("executor.storage.provider_invalid", e.getMessageKey());
        assertArrayEquals(new String[]{"ftp", "aliyun-oss/local/s3"}, paramsOf(e));
        assertTrue(e.getMessage().contains("ftp"), "value named: " + e.getMessage());
        assertTrue(e.getMessage().contains(StorageBackendRefusals.SYSTEM_SETTINGS),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void localRootMissingPointsAtSettings() {
        ServiceException e = StorageBackendRefusals.localRootMissing();
        assertEquals("executor.storage.local_root_missing", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("storage.local-root"),
                "config key named: " + e.getMessage());
    }

    @Test
    void pathInvalidNamesTheOffendingPrefix() {
        ServiceException e = StorageBackendRefusals.pathInvalid("../etc");
        assertEquals("executor.storage.path_invalid", e.getMessageKey());
        assertArrayEquals(new String[]{"../etc"}, paramsOf(e));
        assertTrue(e.getMessage().contains("rec-2"), "example named: " + e.getMessage());
    }

    @Test
    void ossTransferFailuresCarryKeyAndUpstream() {
        ServiceException upload = StorageBackendRefusals.ossUploadFailed("InvalidAccessKeyId");
        assertEquals("executor.storage.oss_upload_failed", upload.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), upload.getCode());
        assertArrayEquals(new String[]{"InvalidAccessKeyId"}, paramsOf(upload));
        assertTrue(upload.getMessage().contains("storage.oss.endpoint"),
                "config key named: " + upload.getMessage());

        ServiceException list = StorageBackendRefusals.ossListFailed("NoSuchBucket");
        assertEquals("executor.storage.oss_list_failed", list.getMessageKey());
        assertArrayEquals(new String[]{"NoSuchBucket"}, paramsOf(list));
        assertTrue(list.getMessage().contains("testpike-assets"),
                "example bucket named: " + list.getMessage());

        ServiceException presign = StorageBackendRefusals.ossPresignFailed("timeout");
        assertEquals("executor.storage.oss_presign_failed", presign.getMessageKey());
        assertArrayEquals(new String[]{"timeout"}, paramsOf(presign));
        assertTrue(presign.getMessage().contains(StorageBackendRefusals.SYSTEM_SETTINGS),
                "repair entry quoted: " + presign.getMessage());
    }

    @Test
    void ossConfigurationGapsNameTheSettingsEntry() {
        ServiceException credentials = StorageBackendRefusals.ossCredentialsRequired();
        assertEquals("executor.storage.oss_credentials_required", credentials.getMessageKey());
        assertEquals(0, paramsOf(credentials).length);
        assertTrue(credentials.getMessage().contains("storage.oss.access-key-id"),
                "config key named: " + credentials.getMessage());
        assertTrue(credentials.getMessage().contains("storage.oss.access-key-secret"),
                "config key named: " + credentials.getMessage());
        assertTrue(credentials.getMessage().contains(StorageBackendRefusals.SYSTEM_SETTINGS),
                "repair entry quoted: " + credentials.getMessage());

        ServiceException bucket = StorageBackendRefusals.ossBucketRequired();
        assertEquals("executor.storage.oss_bucket_required", bucket.getMessageKey());
        assertEquals(0, paramsOf(bucket).length);
        assertTrue(bucket.getMessage().contains("storage.oss.bucket"),
                "config key named: " + bucket.getMessage());
        assertTrue(bucket.getMessage().contains("testpike-assets"),
                "example bucket named: " + bucket.getMessage());
    }
}
