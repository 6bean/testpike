package com.sixbean.testpike.api.ci.domain.component;

import com.sixbean.testpike.api.ci.api.dto.CiRunInput;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class CiRunValidationTest {

    private final CiRunValidator validator = new CiRunValidator();

    @Test
    void batchPathValidInputPasses() {
        validator.validate(new CiRunInput(7L, null, null, null,
                Map.of("url", "https://ci.example.com")));
    }

    @Test
    void profilePathWithProjectAndEnvPasses() {
        validator.validate(new CiRunInput(null, "smoke-template", 3L, 5L, null));
    }

    @Test
    void missingBothBatchAndProfileRejectedNamingBothFields() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> validator.validate(new CiRunInput(null, null, null, null, null)));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("exactly one"), ex.getMessage());
        assertTrue(ex.getMessage().contains("batch") && ex.getMessage().contains("profile"),
                "message must name both accepted fields: " + ex.getMessage());
    }

    @Test
    void settingBothBatchAndProfileRejectedWithGuidance() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> validator.validate(new CiRunInput(7L, "smoke-template", 3L, null, null)));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("cannot both be set"), ex.getMessage());
    }

    @Test
    void profilePathWithoutProjectIdRejected() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> validator.validate(new CiRunInput(null, "smoke-template", null, 5L, null)));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("projectId"), ex.getMessage());
    }

    @Test
    void unknownEnvOverrideKeyRejectedListingValidKeys() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> validator.validate(new CiRunInput(7L, null, null, null,
                        Map.of("pass", "hunter2"))));
        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertTrue(ex.getMessage().contains("url") && ex.getMessage().contains("accountRef"),
                "message must list the valid keys: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("pass"), "message must name the offending key: " + ex.getMessage());
    }

    @Test
    void bothValidEnvOverrideKeysPass() {
        validator.validate(new CiRunInput(7L, null, null, null,
                Map.of("url", "https://ci.example.com", "accountRef", "acct-ref-1")));
    }
}
