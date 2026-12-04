package com.sixbean.testpike.core.batch.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Refusal wording for the batch parameter snapshot envelope (assembly and
 * claim-time reverse lookup share one cipher channel).
 *
 * <p>Every sentence names the failing step, quotes the on-screen place that
 * repairs it (the Execution batches page, or the deployment .env for the
 * cipher key) and gives an example of the correct form. Each refusal carries
 * its stable dictionary key; the English sentence stays the fallback for
 * clients that cannot render the key.
 */
public final class BatchParamRefusals {

    /** Page that hosts batch submission and the shared parameter snapshot. */
    public static final String BATCH_ENTRY = "\"Execution batches\" list";

    /** Deployment configuration file that carries the cipher key. */
    public static final String DEPLOY_CONFIG = "deployment .env";

    private BatchParamRefusals() {
    }

    public static ServiceException cipherNotConfigured() {
        String message = "The batch parameter snapshot cannot be encrypted because CONFIG_AES_KEY is"
                + " not configured - add the key to the " + DEPLOY_CONFIG + " and restart the services"
                + " (example: CONFIG_AES_KEY=<32 to 64 hex characters>); nothing was stored";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("batch.paramSnapshot.cipherNotConfigured");
    }

    public static ServiceException encryptFailed() {
        String message = "Encrypting the batch parameter snapshot failed, so this batch was not started"
                + " - resubmit the batch on the " + BATCH_ENTRY + " to rebuild the snapshot"
                + " (example: pick the batch parameters again and submit); if it keeps failing, check"
                + " CONFIG_AES_KEY in the " + DEPLOY_CONFIG;
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("batch.paramSnapshot.encryptFailed");
    }

    public static ServiceException envelopeShapeInvalid() {
        String message = "The stored batch parameter snapshot is not a standard cipher envelope, so it"
                + " cannot be decrypted and the batch falls back to a live parameter lookup - resubmit"
                + " that batch on the " + BATCH_ENTRY + " to generate a new snapshot"
                + " (example: the new batch record is stored as a standard envelope)";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("batch.paramSnapshot.envelopeShapeInvalid");
    }

    public static ServiceException decryptFailed() {
        String message = "Decrypting the batch parameter snapshot failed, usually because the key was"
                + " rotated while old snapshots still carry the previous one - resubmit that batch on the "
                + BATCH_ENTRY + " to rebuild the snapshot (example: keep the old key to decrypt archived"
                + " snapshots before rotating); to read an old value, confirm CONFIG_AES_KEY in the "
                + DEPLOY_CONFIG + " matches the moment the snapshot was stored";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("batch.paramSnapshot.decryptFailed");
    }
}
