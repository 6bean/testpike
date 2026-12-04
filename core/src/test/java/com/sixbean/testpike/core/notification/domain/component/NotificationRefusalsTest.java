package com.sixbean.testpike.core.notification.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the notification refusals: each validated field and
 * each preference batch fault carries its own stable dictionary key, so the
 * interface layer can render the sentence in the user's language while the
 * English fallback still names the offending value and the page that repairs it.
 */
class NotificationRefusalsTest {

    @Test
    void recipientRequiredCarriesItsKey() {
        ServiceException refusal = NotificationRefusals.recipientRequired();
        assertKey(refusal, "notification.create.recipient_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("userId"));
    }

    @Test
    void eventTypeRequiredCarriesItsKey() {
        ServiceException refusal = NotificationRefusals.eventTypeRequired();
        assertKey(refusal, "notification.create.event_type_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("eventType"));
    }

    @Test
    void titleInvalidCarriesItsKey() {
        ServiceException refusal = NotificationRefusals.titleInvalid();
        assertKey(refusal, "notification.create.title_invalid");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("200"));
    }

    @Test
    void contentRequiredCarriesItsKey() {
        ServiceException refusal = NotificationRefusals.contentRequired();
        assertKey(refusal, "notification.create.content_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("content"));
    }

    @Test
    void batchesEmptyCarriesItsKey() {
        ServiceException refusal = NotificationRefusals.batchesEmpty();
        assertKey(refusal, "notification.prefs.batches_empty");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("empty"));
    }

    @Test
    void eventTypeUnknownCarriesTheOffendingValue() {
        ServiceException refusal = NotificationRefusals.eventTypeUnknown("weekly_digest");
        assertKey(refusal, "notification.prefs.event_type_unknown", "weekly_digest");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void eventTypeDuplicatedCarriesTheOffendingValue() {
        ServiceException refusal = NotificationRefusals.eventTypeDuplicated("REVIEW_REMIND");
        assertKey(refusal, "notification.prefs.event_type_duplicated", "REVIEW_REMIND");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void forcedEventLockedCarriesTheOffendingValue() {
        ServiceException refusal = NotificationRefusals.forcedEventLocked("LOGIN_LOCKED");
        assertKey(refusal, "notification.prefs.forced_event_locked", "LOGIN_LOCKED");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }
}
