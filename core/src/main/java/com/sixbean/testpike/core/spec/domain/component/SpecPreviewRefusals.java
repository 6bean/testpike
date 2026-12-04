package com.sixbean.testpike.core.spec.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the interface-list import preview: a missing
 * preview record, a pending extraction, a selection outside the preview and an
 * unparsable parameter skeleton.
 *
 * <p>Every sentence names the offending value and the literal entry that
 * repairs it, carries a stable dictionary key plus positional values, and keeps
 * the English sentence as the fallback for clients that cannot render the key.
 */
public final class SpecPreviewRefusals {

    private SpecPreviewRefusals() {
    }

    public static ServiceException previewNotFound(long previewId) {
        String message = "Import preview " + previewId + " was not found: the record may have been"
                + " cleaned up. Click \"Import contract\" on the interface list page (the interface"
                + " list page) to start a new import, or pick another preview record in the wizard";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("spec.preview.not_found", previewId);
    }

    public static ServiceException extractionPending() {
        String message = "The interface extraction for this document has no result yet: the task may"
                + " still be running or was never started. Reopen the interface list page (the"
                + " interface list page) and click \"Import contract\" to start the extraction again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("spec.preview.extraction_pending");
    }

    public static ServiceException keyNotInPreview(String key) {
        String message = "The selected interface \"" + key + "\" is not in this preview list (the"
                + " preview may have expired or been replaced). Reopen the preview on the interface"
                + " list page (the interface list page) and select only the interfaces shown in the"
                + " current list";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.preview.key_not_in_list", key);
    }

    public static ServiceException skeletonParseFailed() {
        String message = "The parameter skeleton could not be parsed, so no request was generated."
                + " Fill the parameters by hand in the request editing form and retry; if it keeps"
                + " failing, reopen \"Import contract\" on the interface list page (the interface"
                + " list page) and extract again";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.preview.skeleton_parse_failed");
    }
}
