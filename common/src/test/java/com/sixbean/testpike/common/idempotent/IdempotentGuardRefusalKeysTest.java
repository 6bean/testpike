package com.sixbean.testpike.common.idempotent;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A duplicate in-flight request must refuse with a stable message key so the
 * page can tell the caller the same submission is still running and that a
 * retry is unnecessary.
 */
class IdempotentGuardRefusalKeysTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> ops = mock(ValueOperations.class);
    private final IdempotentGuard guard = new IdempotentGuard(redis);

    @Test
    void duplicateInFlightCarriesKey() {
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        when(ops.get(anyString())).thenReturn("E:other-token");

        ServiceException refusal = org.junit.jupiter.api.Assertions.assertThrows(ServiceException.class,
                () -> guard.execute("probe", () -> "unused"));

        assertEquals("common.idempotent.duplicate_in_flight", refusal.getMessageKey());
    }
}
