package com.sixbean.testpike.core.quality.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.behavior.domain.component.GoldenDriftGate;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.cost.domain.service.CostService;
import com.sixbean.testpike.core.judge.domain.service.JudgeCalibrationProfileService;
import com.sixbean.testpike.core.tags.domain.service.ComplianceFrameworkCoverageService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * The quality aggregate accepts a yyyy-MM month. A malformed value must refuse
 * with a stable message key and the rejected value echoed back, so the caller
 * can render the format hint in the reader's language.
 */
class QualityPipelineRefusalKeysTest {

    private final QualityPipelineServiceImpl service = new QualityPipelineServiceImpl(
            mock(NamedParameterJdbcTemplate.class),
            mock(JudgeCalibrationProfileService.class),
            mock(GoldenDriftGate.class),
            mock(CostService.class),
            mock(ConfigService.class),
            mock(ComplianceFrameworkCoverageService.class));

    @Test
    void malformedMonthCarriesKeyAndItsValue() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.aggregate(1L, "2026-13"));

        assertEquals("quality.pipeline.month_format_invalid", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"2026-13"}, refusal.getParams());
    }
}
