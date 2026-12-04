package com.sixbean.testpike.common.exception;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.config.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A validation refusal must be able to carry the stable dictionary key and its
 * interpolation values to the client, while a refusal built without a key keeps
 * the legacy sentence exactly as before.
 */
class ValidationExceptionKeyContractTest {

    @Test
    void keyAndParamsTravelWithTheRefusal() {
        ValidationException refusal = new ValidationException("rule parameter must be an integer")
                .withMessageKey("judge.rule.param_not_integer", "timeout", "abc");

        assertEquals("judge.rule.param_not_integer", refusal.refusalKey().key());
        assertArrayEquals(new Object[]{"timeout", "abc"}, refusal.refusalKey().params());
        assertEquals("rule parameter must be an integer", refusal.getMessage());
    }

    @Test
    void refusalWithoutKeyKeepsTheLegacySentenceUntouched() {
        ValidationException refusal = new ValidationException("plain validation sentence");

        assertNull(refusal.refusalKey());

        ResponseEntity<Response<Void>> response =
                new GlobalExceptionHandler().handleValidation(refusal);
        assertEquals("plain validation sentence", response.getBody().getMsg());
        assertNull(response.getBody().getMessageKey());
        assertNull(response.getBody().getParams());
    }

    @Test
    void handlerForwardsKeyAndParams() {
        ValidationException refusal = new ValidationException("rule parameter must be an integer")
                .withMessageKey("judge.rule.param_not_integer", "timeout", "abc");

        ResponseEntity<Response<Void>> response =
                new GlobalExceptionHandler().handleValidation(refusal);
        assertEquals("judge.rule.param_not_integer", response.getBody().getMessageKey());
        assertArrayEquals(new Object[]{"timeout", "abc"}, response.getBody().getParams());
        assertEquals("rule parameter must be an integer", response.getBody().getMsg());
    }
}
