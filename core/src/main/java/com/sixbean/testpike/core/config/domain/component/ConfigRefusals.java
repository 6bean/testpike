package com.sixbean.testpike.core.config.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for encrypted configuration values: an
 * encryption failure, a decryption failure and a missing cipher key.
 *
 * <p>Every sentence names the failing operation and the literal entry that
 * repairs it, carries a stable dictionary key, and keeps the English sentence
 * as the fallback for clients that cannot render the key.
 */
public final class ConfigRefusals {

    private ConfigRefusals() {
    }

    public static ServiceException encryptFailed() {
        String message = "The sensitive value could not be encrypted and was not saved."
                + " Reopen \"Settings > Configuration Management\" and save the entry again;"
                + " if it keeps failing, check the config errors in the service log";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("config.cipher.encrypt_failed");
    }

    public static ServiceException decryptFailed() {
        String message = "The stored sensitive value could not be decrypted and cannot be restored."
                + " Enter the value again in \"Settings > Configuration Management\" and save it;"
                + " if it keeps failing, check whether CONFIG_AES_KEY in the deployment .env was changed";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("config.cipher.decrypt_failed");
    }

    public static ServiceException keyMissing() {
        String message = "CONFIG_AES_KEY is not configured, so sensitive values cannot be encrypted"
                + " or saved. Add the key to the .env file in the deployment directory (generate one"
                + " with openssl rand -hex 32) and restart the services, then save the entry again";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("config.cipher.key_missing");
    }
}
