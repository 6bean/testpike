package com.sixbean.testpike.core.reportcenter.domain.component;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;

/**
 * Key-anchor contract for the program quality overview refusals: a non-positive
 * program id, an inverted window and a malformed window bound each carry a
 * stable dictionary key plus the offending values, while the English fallback
 * sentence still names them.
 */
class ProgramOverviewRefusalsTest {

    @Test
    void programIdInvalidCarriesTheReceivedValue() {
        assertKey(ProgramOverviewRefusals.programIdInvalid(0L), "program.overview.id_invalid", "0");
    }

    @Test
    void periodInvertedCarriesBothBounds() {
        LocalDateTime from = LocalDateTime.of(2026, 11, 1, 0, 0);
        LocalDateTime to = LocalDateTime.of(2026, 10, 1, 0, 0);
        assertKey(ProgramOverviewRefusals.periodInverted(from, to),
                "program.overview.period_inverted", from.toString(), to.toString());
    }

    @Test
    void periodInvalidNamesTheFieldTheValueAndTheParameter() {
        assertKey(ProgramOverviewRefusals.periodInvalid("Period start", "2026/10/01", "periodFrom"),
                "program.overview.period_invalid", "Period start", "2026/10/01", "periodFrom");
    }
}
