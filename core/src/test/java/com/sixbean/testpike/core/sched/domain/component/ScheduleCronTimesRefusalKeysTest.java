package com.sixbean.testpike.core.sched.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Cron expressions are validated before a schedule is saved and before the
 * next-fire preview is computed; both refusals carry the stable message key
 * plus the rejected expression so the reader-language sentence renders.
 */
class ScheduleCronTimesRefusalKeysTest {

    @Test
    void saveValidationCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> ScheduleCronTimes.validate("0 30 2 * *"));

        assertEquals("scheduler.cron.invalid", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"0 30 2 * *"}, refusal.getParams());
    }

    @Test
    void previewRejectionCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> ScheduleCronTimes.nextFires("every midnight", java.time.Instant.now(), 3));

        assertEquals("scheduler.cron.invalid", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"every midnight"}, refusal.getParams());
    }
}
