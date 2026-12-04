package com.sixbean.testpike.core.webelement.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The census family refusals (census, ledger drafts, script reference drafts)
 * must carry their stable message keys so the reader sees the sentence in
 * their own language; the backend sentences stay the fallback.
 */
class WebElementCensusFamilyRefusalKeysTest {

    @Test
    void censusWithoutProjectCarriesStableKey() {
        WebElementCensusServiceImpl service = new WebElementCensusServiceImpl(null, null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.censusProject(null));

        assertEquals("webelement.census.project_required", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void ledgerDraftsWithoutProjectCarriesStableKey() {
        WebElementCensusMigrationServiceImpl service =
                new WebElementCensusMigrationServiceImpl(null, null, null, null, null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.postLedgerDrafts(0L));

        assertEquals("webelement.ledger_drafts.project_required", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void scriptRefDraftsWithoutProjectCarriesStableKey() {
        WebElementCensusScriptMigrationServiceImpl service =
                new WebElementCensusScriptMigrationServiceImpl(null, null, null, null, null, null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.postScriptRefDrafts(null));

        assertEquals("webelement.script_ref_drafts.project_required", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }
}
