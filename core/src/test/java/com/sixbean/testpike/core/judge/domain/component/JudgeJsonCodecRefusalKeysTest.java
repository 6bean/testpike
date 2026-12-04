package com.sixbean.testpike.core.judge.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A payload the JSON writer cannot serialize must be refused with the
 * dictionary key.
 */
class JudgeJsonCodecRefusalKeysTest {

    @Test
    void unserializablePayloadCarriesStableKey() {
        Map<String, Object> recursive = new HashMap<>();
        recursive.put("self", recursive);
        JudgeJsonCodec codec = new JudgeJsonCodec(new ObjectMapper());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> codec.write(recursive));

        assertEquals("judge.payload.serialize_failed", refusal.getMessageKey());
    }
}
