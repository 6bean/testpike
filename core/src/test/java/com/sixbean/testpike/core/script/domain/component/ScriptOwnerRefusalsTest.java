package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The owner-only script refusals carry a stable dictionary key plus the values
 * they quote, so the client can render them in the user language; the English
 * sentence stays as the fallback text.
 */
class ScriptOwnerRefusalsTest {

    @Test
    void regexRefusalsCarryKeysAndQuotedMatchType() {
        ServiceException operatorMissing = ScriptOwnerRefusals.regexOperatorMissing();
        assertEquals("script.owner.regex_operator_missing", operatorMissing.getMessageKey());
        assertEquals(0, operatorMissing.getParams().length);
        assertTrue(operatorMissing.getMessage().contains("\"Case management\""),
                operatorMissing.getMessage());

        ServiceException ownerOnly = ScriptOwnerRefusals.regexOwnerRequired("regex");
        assertEquals("script.owner.regex_owner_required", ownerOnly.getMessageKey());
        assertEquals(1, ownerOnly.getParams().length);
        assertEquals("regex", ownerOnly.getParams()[0]);
        assertTrue(ownerOnly.getMessage().contains("matchType=regex"), ownerOnly.getMessage());
    }

    @Test
    void codeStepRefusalsCarryKeysAndNameTheRepairEntry() {
        ServiceException operatorMissing = ScriptOwnerRefusals.codeStepOperatorMissing();
        assertEquals("script.owner.code_step_operator_missing", operatorMissing.getMessageKey());
        assertNotNull(operatorMissing.getMessage());

        ServiceException ownerOnly = ScriptOwnerRefusals.codeStepOwnerRequired();
        assertEquals("script.owner.code_step_owner_required", ownerOnly.getMessageKey());
        assertEquals(0, ownerOnly.getParams().length);
        assertTrue(ownerOnly.getMessage().contains("perm:script:code-step"),
                ownerOnly.getMessage());
    }

    @Test
    void refusalsUseForbiddenStatusCode() {
        Integer forbidden = BizErrorCode.FORBIDDEN;
        assertEquals(forbidden, ScriptOwnerRefusals.regexOperatorMissing().getCode());
        assertEquals(forbidden, ScriptOwnerRefusals.regexOwnerRequired("regex").getCode());
        assertEquals(forbidden, ScriptOwnerRefusals.codeStepOperatorMissing().getCode());
        assertEquals(forbidden, ScriptOwnerRefusals.codeStepOwnerRequired().getCode());
    }
}
