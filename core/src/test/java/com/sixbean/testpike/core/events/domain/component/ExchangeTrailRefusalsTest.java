package com.sixbean.testpike.core.events.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the exchange-trail read-door refusals: each refusal
 * carries its own stable dictionary key and the positional values the locale
 * sentence interpolates, while the English fallback still names the offending
 * input and the entry that repairs it.
 */
class ExchangeTrailRefusalsTest {

    @Test
    void unsealedShapeCarriesItsKey() {
        ServiceException refusal = ExchangeTrailRefusals.unsealedShape("authorization");
        assertKey(refusal, "events.trail.unsealed_shape", "authorization");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Process details drawer"));
    }

    @Test
    void fieldNotSealedCarriesItsKey() {
        ServiceException refusal = ExchangeTrailRefusals.fieldNotSealed("cookie", "authorization, set-cookie");
        assertKey(refusal, "events.trail.field_not_sealed", "cookie", "authorization, set-cookie");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void rowMissingCarriesItsKey() {
        ServiceException refusal = ExchangeTrailRefusals.rowMissing("steps-repair", 4721L);
        assertKey(refusal, "events.trail.row_missing", "steps-repair", 4721L);
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
    }

    @Test
    void stepNotOwnedCarriesItsKey() {
        ServiceException refusal = ExchangeTrailRefusals.stepNotOwned(4721L);
        assertKey(refusal, "events.trail.step_not_owned", 4721L);
        assertEquals(BizErrorCode.FORBIDDEN, refusal.getCode());
    }
}
