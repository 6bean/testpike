package com.sixbean.testpike.core.comment.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the comment creation refusals: every rejected request
 * carries a stable dictionary key so the interface layer renders it in the
 * user's language, the offending value travels as a positional parameter, and
 * the English fallback still names that value plus the screen that repairs it.
 */
class CommentRefusalsTest {

    @Test
    void hostIdNamesCurrentValue() {
        ServiceException refusal = CommentRefusals.hostIdInvalid(0);
        assertKey(refusal, "comment.create.host_id_invalid", "0");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("the review workbench page"));
        assertTrue(refusal.getMessage().contains("the case management page"));
    }

    @Test
    void emptyContentPointsAtTheCommentBox() {
        ServiceException refusal = CommentRefusals.contentRequired();
        assertKey(refusal, "comment.create.content_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("comment box"));
    }

    @Test
    void tooLongNamesLimitAndSubmittedLength() {
        ServiceException refusal = CommentRefusals.contentTooLong(2000, 2400);
        assertKey(refusal, "comment.create.content_too_long", "2000", "2400");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("split it into several comments"));
    }

    @Test
    void hostTypeNamesCurrentValue() {
        ServiceException refusal = CommentRefusals.hostTypeInvalid("unknown");
        assertKey(refusal, "comment.host.type_invalid", "unknown");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("supported: review, case, batch report, defect"));
    }
}
