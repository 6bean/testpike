package com.sixbean.testpike.core.ai.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the scenario preview ledger: the
 * requirement text handed to the enumeration leg and the stored scenario,
 * selection and dispute payloads read back for the selection UI.
 *
 * <p>Every sentence names the offending input or batch, quotes the on-screen
 * entry that repairs it and states whether anything was stored. Each refusal
 * carries its stable dictionary key; the English sentence stays as the
 * fallback for clients that cannot render the key.
 */
public final class ScenarioPreviewRefusals {

    /** Page that starts a scenario preview and lists its batches. */
    public static final String GENERATION_ENTRY = "\"AI Generate\" page";

    /** Page that hosts requirement points usable as preview input. */
    public static final String REQUIREMENTS_ENTRY = "\"Requirements\" page";

    private ScenarioPreviewRefusals() {
    }

    public static ServiceException requirementBlank() {
        String message = "The scenario preview was not started: the requirement content is empty -"
                + " enter the requirement description in the requirement input of the "
                + GENERATION_ENTRY + " (for example \"the checkout page applies the coupon\"), or"
                + " pick requirement points on the " + REQUIREMENTS_ENTRY
                + " and start the preview from there; nothing was enumerated";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("ai.scenarioPreview.requirement_required");
    }

    public static ServiceException serializationFailed() {
        String message = "The scenario preview draft was not stored: the scenarios returned by the"
                + " AI service could not be serialized to JSON - start the preview again from the "
                + GENERATION_ENTRY + "; if it keeps failing, check the server log of the core"
                + " service and contact the administrator, the batch has no stored rows";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("ai.scenarioPreview.serialize_failed");
    }

    public static ServiceException selectionUnreadable(long batchId) {
        String message = "The stored scenario preview is unreadable: the selection list of batch #"
                + batchId + " is damaged, so the selection view cannot be opened - start the"
                + " preview again for this batch from the " + GENERATION_ENTRY
                + "; no scenario was selected";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("ai.scenarioPreview.selection_unreadable", batchId);
    }

    public static ServiceException disputesUnreadable(long batchId) {
        String message = "The stored scenario preview is unreadable: the residual disputes of batch #"
                + batchId + " are damaged, so the selection view cannot be opened - start the"
                + " preview again for this batch from the " + GENERATION_ENTRY
                + "; no scenario was selected";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("ai.scenarioPreview.disputes_unreadable", batchId);
    }
}
