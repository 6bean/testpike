package com.sixbean.testpike.core.storage.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the storage connectivity probe: an
 * unsupported or missing provider, a provider value outside the accepted list
 * and a local provider without a root directory.
 *
 * <p>Every sentence names the received value and the literal entry that
 * repairs it, carries a stable dictionary key plus positional values, and keeps
 * the English sentence as the fallback for clients that cannot render the key.
 */
public final class StorageProbeRefusals {

    private StorageProbeRefusals() {
    }

    public static ServiceException providerUnsupported(String provider) {
        String message = "The storage probe does not support provider: " + provider
                + ". Pick a supported provider in the storage probe form (System settings page)"
                + " and retry the probe";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.probe.provider_unsupported", provider);
    }

    public static ServiceException providerRequired(String supported) {
        String message = "The storage provider is required; accepted values: " + supported
                + ". Select one in the storage probe form (System settings page) and retry the probe";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.probe.provider_required", supported);
    }

    public static ServiceException providerInvalid(String supported, String raw) {
        String message = "The storage provider only accepts " + supported + " (current value \""
                + raw + "\"). Change it to one of the listed values in the storage probe form"
                + " (System settings page) and retry the probe";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.probe.provider_invalid", supported, raw);
    }

    public static ServiceException localRootMissing() {
        String message = "Local storage is not configured: set the storage.local-root directory"
                + " (or the localRoot field). Configure it in System settings (System settings page)"
                + " by searching for storage.local-root, then retry the probe";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("storage.probe.local_root_missing");
    }
}
