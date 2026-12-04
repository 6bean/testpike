package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A production host that the family may not crawl must refuse with the stable
 * message key and the parameters the reader needs to recover: which feature was
 * blocked, the URL, the matched host and the allow-prod key to turn on.
 */
class ProductionDispatchDoorRefusalKeysTest {

    private final ProdBlacklistGuard guard = mock(ProdBlacklistGuard.class);
    private final SystemConfigReader configReader = mock(SystemConfigReader.class);
    private final ProductionDispatchDoor door = new ProductionDispatchDoor(guard, configReader);

    @Test
    void productionHostRefusalCarriesStableKeyAndParameters() {
        when(guard.matches("https://shop.example.com/checkout")).thenReturn(true);
        when(configReader.getBoolean("survey.allow-prod", false)).thenReturn(false);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.refuseProductionHost("https://shop.example.com/checkout",
                        "survey.allow-prod",
                        new ProductionRefusalWordings("Whole-site survey", "start URL",
                                "crawl", "crawl", "staging URL")));

        assertEquals("executor.production_host.refused", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"Whole-site survey", "https://shop.example.com/checkout",
                "shop.example.com", "survey.allow-prod"}, refusal.getParams());
    }

    @Test
    void allowedHostPassesWithoutRefusal() {
        when(guard.matches("https://staging.example.com/checkout")).thenReturn(false);

        door.refuseProductionHost("https://staging.example.com/checkout", "survey.allow-prod",
                new ProductionRefusalWordings("Whole-site survey", "start URL",
                        "crawl", "crawl", "staging URL"));
    }

    @Test
    void productionWriteRefusedWhenMasterKeyIsOffEvenIfThisRequestWasConfirmed() {
        when(guard.matches("https://shop.example.com/checkout")).thenReturn(true);
        when(configReader.getBoolean("element.survey.allow-prod-write", false)).thenReturn(false);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.refuseUnconfirmedProductionWrite("post",
                        "https://shop.example.com/checkout", true,
                        "element.survey.allow-prod-write", SURVEY_WORDINGS));

        assertEquals("executor.production_write.refused", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"Survey this page", "POST",
                        "https://shop.example.com/checkout", "shop.example.com",
                        "element.survey.allow-prod-write"}, refusal.getParams(),
                "the refusal must name the method, url, matched host and the key to turn on");
    }

    @Test
    void productionWriteRefusedWhenThisRequestWasNotConfirmed() {
        when(guard.matches("https://shop.example.com/checkout")).thenReturn(true);
        when(configReader.getBoolean("element.survey.allow-prod-write", false)).thenReturn(true);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.refuseUnconfirmedProductionWrite("PUT",
                        "https://shop.example.com/checkout", false,
                        "element.survey.allow-prod-write", SURVEY_WORDINGS));

        assertEquals("executor.production_write.unconfirmed", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"Survey this page", "PUT",
                "https://shop.example.com/checkout", "shop.example.com",
                "element.survey.allow-prod-write"}, refusal.getParams());
    }

    @Test
    void readMethodAndNonProductionTargetPassWithoutRefusal() {
        door.refuseUnconfirmedProductionWrite("GET", "https://shop.example.com/checkout", false,
                "element.survey.allow-prod-write", SURVEY_WORDINGS);

        when(guard.matches("https://staging.example.com/checkout")).thenReturn(false);
        door.refuseUnconfirmedProductionWrite("DELETE", "https://staging.example.com/checkout", false,
                "element.survey.allow-prod-write", SURVEY_WORDINGS);
    }

    private static final ProductionRefusalWordings SURVEY_WORDINGS = new ProductionRefusalWordings(
            "Survey this page", "page URL", "run a survey", "run a survey", "page URL");
}
