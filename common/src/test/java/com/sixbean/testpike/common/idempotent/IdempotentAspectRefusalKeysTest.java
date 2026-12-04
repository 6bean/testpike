package com.sixbean.testpike.common.idempotent;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A duplicate in-flight request routed through the aspect must refuse with the
 * same stable message key as the guard, so both entry points render the one
 * locale sentence while the Chinese text stays as the fallback.
 */
class IdempotentAspectRefusalKeysTest {

    @Test
    @SuppressWarnings("unchecked")
    void duplicateInFlightCarriesKey() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        when(ops.get(anyString())).thenReturn("E:other-token");

        AspectJProxyFactory factory = new AspectJProxyFactory(new IdempotentDemoService());
        factory.addAspect(new IdempotentAspect(redis));
        factory.setProxyTargetClass(true);
        IdempotentDemoService proxy = factory.getProxy();

        ServiceException refusal = assertThrows(ServiceException.class, () -> proxy.echo("probe"));
        assertEquals("common.idempotent.duplicate_in_flight", refusal.getMessageKey());
    }
}
