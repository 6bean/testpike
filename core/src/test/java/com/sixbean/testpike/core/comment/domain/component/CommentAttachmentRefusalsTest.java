package com.sixbean.testpike.core.comment.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the comment attachment refusals: each refusal carries
 * its stable dictionary key with the offending id as a positional value, and the
 * English fallback keeps the literal repair entry.
 */
class CommentAttachmentRefusalsTest {

    @Test
    void missingCommentCarriesItsId() {
        ServiceException refusal = CommentAttachmentRefusals.commentMissing(17L);
        assertKey(refusal, "comment.attachment.comment_missing", "17");
        assertTrue(refusal.getMessage().contains("Comments section"),
                "fallback sentence must name the section: " + refusal.getMessage());
    }

    @Test
    void missingAttachmentCarriesItsId() {
        ServiceException refusal = CommentAttachmentRefusals.attachmentMissing(987654L);
        assertKey(refusal, "comment.attachment.attachment_missing", "987654");
        assertTrue(refusal.getMessage().contains("refresh the Comments section"),
                "fallback sentence must name the repair step: " + refusal.getMessage());
    }

    @Test
    void invisibleWriteCarriesItsKey() {
        ServiceException refusal = CommentAttachmentRefusals.writeInvisible();
        assertEquals("comment.attachment.write_invisible", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("object storage"),
                "fallback sentence must name the service to check: " + refusal.getMessage());
    }
}
