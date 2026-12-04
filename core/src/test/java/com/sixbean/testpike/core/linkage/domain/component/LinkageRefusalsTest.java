package com.sixbean.testpike.core.linkage.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the linkage refusals: the impact graph query entry and
 * the proposal snapshot write each carry a stable dictionary key plus the values
 * the sentence names, so the interface layer can render them in the user's
 * language while the English fallback still quotes the repairing entry.
 */
class LinkageRefusalsTest {

    @Test
    void graphKindUnsupportedCarriesTheOffendingKind() {
        ServiceException refusal = LinkageRefusals.graphKindUnsupported("suite");
        assertKey(refusal, "linkage.graph.unsupported_kind", "suite");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("list page"), "repair entry must appear literally");
    }

    @Test
    void graphStartMissingCaseCarriesKindAndId() {
        ServiceException refusal = LinkageRefusals.graphStartMissingCase("case", 42L);
        assertKey(refusal, "linkage.graph.start_missing_case", "case", 42L);
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Cases"), "repair entry must appear literally");
    }

    @Test
    void graphStartMissingOtherCarriesKindAndId() {
        ServiceException refusal = LinkageRefusals.graphStartMissingOther("api_spec", 7L);
        assertKey(refusal, "linkage.graph.start_missing_other", "api_spec", 7L);
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Page"), "repair entry must appear literally");
    }

    @Test
    void proposalImpactRequiredCarriesItsKey() {
        ServiceException refusal = LinkageRefusals.proposalImpactRequired();
        assertKey(refusal, "linkage.proposal.impact_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("impactId"), "refusal must name the missing field");
        assertTrue(refusal.getMessage().contains("Pending Uncommitted Changes"),
                "repair entry must appear literally");
    }

    @Test
    void proposalContentRequiredCarriesItsKey() {
        ServiceException refusal = LinkageRefusals.proposalContentRequired();
        assertKey(refusal, "linkage.proposal.content_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Unavailability Reason"),
                "repair entry must appear literally");
    }

    @Test
    void proposalImpactMissingCarriesTheRowId() {
        ServiceException refusal = LinkageRefusals.proposalImpactMissing(321L);
        assertKey(refusal, "linkage.proposal.impact_missing", 321L);
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("administrator"),
                "refusal must name the escalation path");
    }
}
