package com.sixbean.testpike.core.storage.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the storage configuration form: missing
 * local root directory, missing object storage parameters, unsupported
 * provider values, and a presigned URL lifetime that is not a whole number of
 * minutes or falls outside the accepted range.
 *
 * <p>Every sentence names the offending value, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 */
public final class StorageConfigRefusals {

    public static final String KEY_LOCAL_ROOT = "storage.local-root";

    private StorageConfigRefusals() {
    }

    public static ServiceException localRootMissing() {
        String message = "The local storage provider needs " + KEY_LOCAL_ROOT
                + " (the directory that receives saved files) - fill that parameter in"
                + " System settings > Configuration management, then save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.config.local_root_missing");
    }

    public static ServiceException ossParametersMissing(String missingKeys) {
        String message = "The aliyun-oss storage provider needs " + missingKeys
                + " (currently missing) - fill these parameters in System settings >"
                + " Configuration management, then save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.config.oss_parameters_missing", missingKeys);
    }

    public static ServiceException providerUnsupported(String raw, String supported) {
        String message = "Storage provider must be one of " + supported
                + " (current value \"" + raw + "\") - change it to one of those values in"
                + " System settings > Configuration management";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.config.provider_unsupported", raw, supported);
    }

    public static ServiceException ttlNotInteger(String raw) {
        String message = "The presigned URL lifetime must be a whole number of minutes"
                + " (current value \"" + raw + "\") - enter digits only in System settings >"
                + " Configuration management, then save again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.config.ttl_not_integer", raw);
    }

    public static ServiceException ttlOutOfRange(long minutes, long min, long max) {
        String message = "The presigned URL lifetime must be between " + min + " and " + max
                + " minutes (the 7-day cap comes from object storage signing; current "
                + minutes + ") - enter a whole number of minutes in that range in"
                + " System settings > Configuration management";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.config.ttl_out_of_range", String.valueOf(minutes),
                        String.valueOf(min), String.valueOf(max));
    }
}
