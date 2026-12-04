package com.sixbean.testpike.core.comment.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for comment attachments: an attachment hung on
 * a missing comment, a download of a missing attachment and an attachment that
 * cannot be read back right after it was written.
 *
 * <p>Every sentence names the offending value and the literal entry that
 * repairs it, carries a stable dictionary key with positional values, and keeps
 * the English sentence as the fallback for clients that cannot render the key.
 */
public final class CommentAttachmentRefusals {

    private CommentAttachmentRefusals() {
    }

    public static ServiceException commentMissing(long commentId) {
        String message = "Comment " + commentId + " was not found: an attachment must hang on an"
                + " existing comment. Publish a comment in the Comments section of the detail page"
                + " first, then upload the attachment under that comment";
        return new ServiceException(message, BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("comment.attachment.comment_missing", commentId);
    }

    public static ServiceException attachmentMissing(long attachmentId) {
        String message = "Attachment " + attachmentId + " was not found. Reopen the detail page and"
                + " refresh the Comments section, then pick the attachment row again; if it is still"
                + " missing, upload the file under that comment again";
        return new ServiceException(message, BizErrorCode.NOT_FOUND)
                .withMessageKey("comment.attachment.attachment_missing", attachmentId);
    }

    public static ServiceException writeInvisible() {
        String message = "The attachment was written but cannot be read back (internal consistency"
                + " problem). Upload the attachment again from the Comments section of the detail page;"
                + " if it keeps failing, ask the administrator to check the object storage service";
        return new ServiceException(message, BizErrorCode.INTERNAL_ERROR)
                .withMessageKey("comment.attachment.write_invisible");
    }
}
