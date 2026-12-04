package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the storage backend door: S3-compatible
 * gateway calls, presign grants, bucket bootstrap and the router that picks the
 * provider for a project.
 *
 * <p>Every sentence names the offending input, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the system settings
 * surface. Keep them in sync when the screens change.
 */
public final class StorageBackendRefusals {

    /** System settings surface quoted by the repair paths. */
    public static final String SYSTEM_SETTINGS = "\"System settings\"";

    private StorageBackendRefusals() {
    }

    public static ServiceException credentials() {
        String message = "S3 object storage credentials are missing - fill in S3_ACCESS_KEY and"
                + " S3_SECRET_KEY in the host .env and restart the service"
                + " (example: S3_ACCESS_KEY=access-key-id)";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.credentials_required");
    }

    public static ServiceException uploadFailed(String upstream) {
        String message = "Uploading the file failed: " + upstream
                + " - confirm the S3 gateway is reachable and retry the upload"
                + " (example endpoint http://127.0.0.1:8333)";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.upload_failed", upstream);
    }

    public static ServiceException presignPutFailed(String upstream) {
        String message = "Creating the presigned upload grant failed: " + upstream
                + " - check the storage backend and credentials in " + SYSTEM_SETTINGS
                + " and retry";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.presign_put_failed", upstream);
    }

    public static ServiceException presignGetFailed(String upstream) {
        String message = "Creating the presigned download grant failed: " + upstream
                + " - check the storage backend and credentials in " + SYSTEM_SETTINGS
                + " and retry";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.presign_get_failed", upstream);
    }

    public static ServiceException listFailed(String upstream) {
        String message = "Listing objects failed: " + upstream
                + " - confirm the bucket exists and is readable, then save the storage"
                + " settings again in " + SYSTEM_SETTINGS;
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.list_failed", upstream);
    }

    public static ServiceException bucketInitFailed(String bucket, String upstream) {
        String message = "Initializing the object storage bucket " + bucket + " failed: " + upstream
                + " - confirm the S3 gateway is reachable (S3_ENDPOINT in .env,"
                + " example http://127.0.0.1:8333) and retry";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.bucket_init_failed", bucket, upstream);
    }

    public static ServiceException modeUnsupported(int mode) {
        String message = "Unknown storage mode storage_mode=" + mode
                + " (allowed: 1=system default, 2=local, 3=cloud) - change it in the project"
                + " storage settings and save (example: storage_mode=2)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.storage.mode_unsupported", mode);
    }

    public static ServiceException providerInvalid(String configured, String options) {
        String message = "Invalid storage.provider value: " + configured + " (allowed: " + options
                + ") - change storage.provider to one of these values in " + SYSTEM_SETTINGS;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.storage.provider_invalid", configured, options);
    }

    public static ServiceException localRootMissing() {
        String message = "Local storage is not configured - set the storage.local-root directory"
                + " in " + SYSTEM_SETTINGS + " first (example: /data/testpike-files)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.storage.local_root_missing");
    }

    public static ServiceException pathInvalid(String projectPath) {
        String message = "The project storage path is invalid (contains an out-of-range segment): "
                + projectPath + " - use a bucket prefix or relative sub-directory"
                + " (example: rec-2) and save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("executor.storage.path_invalid", projectPath);
    }

    public static ServiceException ossUploadFailed(String upstream) {
        String message = "Uploading the file to Aliyun OSS failed: " + upstream
                + " - confirm the OSS endpoint is reachable (storage.oss.endpoint in "
                + SYSTEM_SETTINGS + ", example https://oss-cn-hangzhou.aliyuncs.com)"
                + " and restart the upload";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.oss_upload_failed", upstream);
    }

    public static ServiceException ossListFailed(String upstream) {
        String message = "Listing Aliyun OSS objects failed: " + upstream
                + " - confirm the bucket name and read permission, then retry"
                + " (example: bucket=testpike-assets)";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.oss_list_failed", upstream);
    }

    public static ServiceException ossPresignFailed(String upstream) {
        String message = "Creating an Aliyun OSS presigned grant failed: " + upstream
                + " - check the Aliyun OSS credentials in " + SYSTEM_SETTINGS
                + " and retry";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.oss_presign_failed", upstream);
    }

    public static ServiceException ossCredentialsRequired() {
        String message = "Aliyun OSS credentials are not configured - fill in"
                + " storage.oss.access-key-id and storage.oss.access-key-secret"
                + " (K8 encrypted keys) in " + SYSTEM_SETTINGS + " and save; cloud storage"
                + " stays unavailable until both are present";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.oss_credentials_required");
    }

    public static ServiceException ossBucketRequired() {
        String message = "Aliyun OSS storage.oss.bucket is not configured - add the bucket"
                + " name in " + SYSTEM_SETTINGS + " (example: testpike-assets) and save;"
                + " cloud storage stays unavailable until it is set";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("executor.storage.oss_bucket_required");
    }
}
