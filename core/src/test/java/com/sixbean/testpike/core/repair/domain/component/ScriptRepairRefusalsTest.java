package com.sixbean.testpike.core.repair.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the script repair refusals: every sentence the repair
 * workflow can refuse with carries a stable dictionary key plus the offending
 * value as a positional parameter, while the English fallback still names that
 * value and the repair entry.
 */
class ScriptRepairRefusalsTest {

    private static void assertKey(ServiceException refusal, String expectedKey, String param) {
        assertEquals(expectedKey, refusal.getMessageKey());
        Object[] actual = refusal.getParams() == null ? new Object[0] : refusal.getParams();
        assertEquals(1, actual.length);
        assertEquals(param, actual[0]);
        assertTrue(refusal.getMessage().contains(param),
                "fallback sentence must name the offending value: " + param);
    }

    @Test
    void outcomeUnsupportedNamesTheRawValue() {
        ServiceException refusal = ScriptRepairRefusals.outcomeUnsupported("9");
        assertKey(refusal, "repair.service.outcome_unsupported", "9");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("outcome=1"));
    }

    @Test
    void caseNotFoundNamesTheCaseIdAndTheListEntry() {
        ServiceException refusal = ScriptRepairRefusals.caseNotFound(4711L);
        assertKey(refusal, "repair.service.case_not_found", "4711");
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Test cases list"));
    }

    @Test
    void sourceTaskNotFoundNamesTheTaskIdAndTheSearchEntry() {
        ServiceException refusal = ScriptRepairRefusals.sourceTaskNotFound(88L);
        assertKey(refusal, "repair.service.source_task_not_found", "88");
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Execution center"));
    }

    @Test
    void environmentChangedNamesTheTaskIdAndTheEnvironmentEntry() {
        ServiceException refusal = ScriptRepairRefusals.environmentChanged(88L);
        assertKey(refusal, "repair.service.environment_changed", "88");
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("Execution environments"));
    }

    @Test
    void recordNotReadableNamesTheRecordIdAndThePanelEntry() {
        ServiceException refusal = ScriptRepairRefusals.recordNotReadable(12L);
        assertKey(refusal, "repair.service.record_unreadable", "12");
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("AI repair records"));
    }
}
