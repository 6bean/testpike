package com.sixbean.testpike.core.usage.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A calibration window outside the allowed day range must refuse with the
 * stable message key and both bounds as parameters.
 */
class UsageCalibrationRefusalKeysTest {

    private final UsageCalibrationServiceImpl service = new UsageCalibrationServiceImpl(null);

    @Test
    void windowOutsideRangeCarriesStableKeyAndTheBounds() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.calibration(0));

        assertEquals("usage.calibration.window_out_of_range", refusal.getMessageKey());
        assertArrayEquals(new Object[]{UsageCalibrationServiceImpl.DAYS_MAX, 0},
                refusal.getParams());
    }
}
