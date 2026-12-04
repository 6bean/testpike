package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the uploaded document gate: a legacy OLE2
 * package behind an OOXML extension, bytes that do not match the declared
 * office extension, and bytes that do not match the declared image extension.
 *
 * <p>Every sentence names the file, the real cause and the literal entry that
 * repairs it, carries a stable dictionary key, and keeps the English sentence
 * as the fallback for clients that cannot render the key.
 */
public final class DocumentFormatRefusals {

    private DocumentFormatRefusals() {
    }

    public static ServiceException legacyPackage(String filename, String realFormat,
                                                 String targetExtension) {
        String message = "The file \"" + filename + "\" is actually a " + realFormat
                + " file (an OLE2 compound document), so renaming it is not enough."
                + " Open it in Office, save it as " + targetExtension + ", and upload it again"
                + " from the \"Upload Document\" button in this dialog";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("document.format.legacy_package", filename, realFormat, targetExtension);
    }

    public static ServiceException packageMismatch(String filename, String targetExtension) {
        String message = "The content of \"" + filename + "\" does not match its extension"
                + " (a disguised file was rejected). Export a standard " + targetExtension
                + " from Office and upload it again from the \"Upload Document\" button in this dialog";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("document.format.package_mismatch", filename, targetExtension);
    }

    public static ServiceException imageMismatch(String filename, String fileType) {
        String message = "The content of \"" + filename + "\" does not match the image extension"
                + " (a disguised file was rejected). Upload a real exported ." + fileType
                + " image again from the \"Upload Document\" button on the \"Requirement Extraction\" page";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("document.format.image_mismatch", filename, fileType);
    }
}
