package com.sixbean.testpike.core.cluster.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the cluster command protocol refusals: every rejected
 * request carries a stable dictionary key (so the interface layer renders it in
 * the user's language) plus the offending field or value as a positional
 * parameter, while the English sentence stays as the fallback and still names
 * that field or value.
 */
class ClusterCommandRefusalsTest {

    @Test
    void claimerIdentityNamesReceivedFields() {
        ServiceException refusal = ClusterCommandRefusals.claimerIdentityRequired("[limit, fingerprint]");
        assertKey(refusal, "cluster.command.claimer_identity_required", "[limit, fingerprint]");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("\"Executor pool\" page"));
        assertTrue(refusal.getMessage().contains("/internal/cluster/enroll-tokens"));
    }

    @Test
    void resultFlagNamesCurrentValue() {
        ServiceException refusal = ClusterCommandRefusals.resultFlagRequired("yes");
        assertKey(refusal, "cluster.command.result_flag_required", "yes");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("/internal/cluster/commands/result"));
    }

    @Test
    void resultFlagToleratesMissingValue() {
        ServiceException refusal = ClusterCommandRefusals.resultFlagRequired("null");
        assertKey(refusal, "cluster.command.result_flag_required", "null");
    }

    @Test
    void missingFieldNamesTheField() {
        ServiceException refusal = ClusterCommandRefusals.fieldRequired("commandId");
        assertKey(refusal, "cluster.command.field_required", "commandId");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("POST /internal/cluster/commands/poll"));
    }

    @Test
    void nonNumericFieldNamesFieldAndValue() {
        ServiceException refusal = ClusterCommandRefusals.fieldNotNumeric("claimerId", "abc");
        assertKey(refusal, "cluster.command.field_not_numeric", "claimerId", "abc");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("\"Executor pool\" page"));
    }

    @Test
    void unknownFieldKeepsTheGenericGuidance() {
        ServiceException refusal = ClusterCommandRefusals.fieldRequired("step");
        assertKey(refusal, "cluster.command.field_required", "step");
        assertTrue(refusal.getMessage().contains("carry the field in the request body"));
    }
}
