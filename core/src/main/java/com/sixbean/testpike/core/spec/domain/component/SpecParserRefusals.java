package com.sixbean.testpike.core.spec.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the OpenAPI contract parser: empty upload,
 * missing version declaration, missing paths, unsupported format, unreadable
 * document and a non-object root node.
 *
 * <p>Every sentence names the offending input, quotes the on-screen entry that
 * repairs it and states the next action. Each refusal carries its stable
 * dictionary key plus positional values; the English sentence stays as the
 * fallback for clients that cannot render the key.
 *
 * <p>Quoted UI labels must match the shipped wording of the interface inventory
 * surface. Keep them in sync when the screens change.
 */
public final class SpecParserRefusals {

    /** Interface inventory surface quoted by the repair paths. */
    private static final String UPLOAD_ENTRY =
            "the \"Upload contract\" dialog on the \"API inventory\" page";

    private SpecParserRefusals() {
    }

    public static ServiceException contentEmpty() {
        String message = "The contract file is empty - pick a non-empty OpenAPI file and upload it"
                + " again from " + UPLOAD_ENTRY + " (JSON must start with an opening brace,"
                + " YAML must contain an openapi section)";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.parse.content_empty");
    }

    public static ServiceException versionUnsupported() {
        String message = "Only OpenAPI 3 documents are accepted - this file has no openapi 3.x"
                + " declaration; add an openapi field with a version such as 3.0.1 and upload it"
                + " again from " + UPLOAD_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.parse.version_unsupported");
    }

    public static ServiceException pathsMissing() {
        String message = "The OpenAPI document has no usable paths section - add a non-empty paths"
                + " block (one entry per path with its method nodes) and upload it again from "
                + UPLOAD_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.parse.paths_missing");
    }

    public static ServiceException formatUnsupported(String specFormat) {
        String message = "Unsupported contract format: " + specFormat
                + " - upload the file as openapi3-json or openapi3-yaml instead"
                + " (entry: " + UPLOAD_ENTRY + ")";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.parse.format_unsupported", specFormat);
    }

    public static ServiceException parseFailed(String errorType) {
        String message = "Reading the contract file failed (" + errorType
                + ") - confirm the content is valid JSON or YAML and upload it again;"
                + " when it still fails, validate the syntax in an editor first";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.parse.parse_failed", errorType);
    }

    public static ServiceException rootNotObject() {
        String message = "The contract file root must be an object - rewrite the document so it"
                + " starts with key/value pairs and upload it again from " + UPLOAD_ENTRY;
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("spec.parse.root_not_object");
    }
}
