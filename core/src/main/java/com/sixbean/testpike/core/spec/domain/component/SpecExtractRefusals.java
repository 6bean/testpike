package com.sixbean.testpike.core.spec.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the interface-list extraction dispatch:
 * a document that is not ready for extraction, a chunk count above the
 * single-run limit and an unreachable message service.
 *
 * <p>Every sentence echoes the offending value, quotes the on-screen entry
 * that repairs it and states the next step. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 */
public final class SpecExtractRefusals {

    private static final String DOCUMENT_LIST_PAGE = "\"Document list\"";

    private SpecExtractRefusals() {
    }

    public static ServiceException documentNotReady(int status) {
        if (status == 0) {
            return new ServiceException(
                    "The document is still being parsed - open the " + DOCUMENT_LIST_PAGE
                            + " page, check the parse state of that row and click"
                            + " \"Import contract\" after parsing finishes",
                    BizErrorCode.STATE_MACHINE_REJECT)
                    .withMessageKey("spec.extract.doc_parsing");
        }
        if (status == 3) {
            return new ServiceException(
                    "The requirement extraction for this document is running - open the "
                            + DOCUMENT_LIST_PAGE + " page, check the state of that row and click"
                            + " \"Import contract\" after the extraction finishes",
                    BizErrorCode.STATE_MACHINE_REJECT)
                    .withMessageKey("spec.extract.doc_extracting");
        }
        return new ServiceException(
                "The document was not parsed successfully, so the interface list cannot be"
                        + " extracted - repair the source file and click \"Upload document\" on the "
                        + DOCUMENT_LIST_PAGE + " page to upload it again",
                BizErrorCode.STATE_MACHINE_REJECT)
                .withMessageKey("spec.extract.doc_not_parsed");
    }

    public static ServiceException tooManyChunks(int chunks, int limit) {
        String message = "The document has " + chunks + " chunks, above the single-run limit of "
                + limit + " - open \"System settings\" (Configuration management), set"
                + " apitest.spec-extract.max-chunks to a higher value and click \"Save\", then start"
                + " the extraction again; alternatively split the document into several files and"
                + " upload them separately";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.extract.too_many_chunks",
                        String.valueOf(chunks), String.valueOf(limit));
    }

    public static ServiceException publishFailed(Throwable cause) {
        return new ServiceException(
                "The interface extraction task could not be submitted because the message service"
                        + " is unreachable - click \"Import contract\" on the " + DOCUMENT_LIST_PAGE
                        + " page to start the extraction again later; if it keeps failing, ask the"
                        + " administrator to check the message service (RabbitMQ) status",
                BizErrorCode.STATE_MACHINE_REJECT, cause)
                .withMessageKey("spec.extract.publish_failed");
    }
}
