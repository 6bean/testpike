package com.sixbean.testpike.core.explore.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.explore.domain.service.ExploreService;
import com.sixbean.testpike.core.executor.domain.component.ProdBlacklistGuard;
import com.sixbean.testpike.core.executor.domain.component.ProductionDispatchDoor;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * Roam dispatch refusals for a missing start URL or a blank goal must carry the
 * stable message key so the dispatch dialog can render them in the reader's
 * language while the backend sentence stays the fallback.
 */
class RoamDispatchRefusalTest {

    private final RoamDispatch dispatch = new RoamDispatch(
            mock(ExploreService.class),
            mock(ProdBlacklistGuard.class),
            mock(ProductionDispatchDoor.class),
            mock(SystemConfigReader.class),
            mock(NamedParameterJdbcTemplate.class),
            mock(ObjectMapper.class));

    @Test
    void blankStartUrlCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> dispatch.dispatch(11L, 22L, "walk the checkout flow", "   ", null));

        assertEquals("explore.roam.start_url_missing", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void blankGoalCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> RoamDispatch.buildGoal("   "));

        assertEquals("explore.roam.goal_missing", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }
}
