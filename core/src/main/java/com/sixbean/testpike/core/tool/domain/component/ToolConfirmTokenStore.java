package com.sixbean.testpike.core.tool.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.config.domain.component.TtlSecondsPolicy;
import com.sixbean.testpike.core.tool.api.dto.ToolConfirmTicket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;


@Component
public class ToolConfirmTokenStore {

    
    static final String KEY_PREFIX = "tool:confirm:";

 
    public static final String TTL_KEY = "ai.tool.confirm-ttl-seconds";

    
    static final long DEFAULT_TTL_SECONDS = 300L;

    private static final Logger log = LoggerFactory.getLogger(ToolConfirmTokenStore.class);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;
    private final ConfigCacheHolder configCacheHolder;

    public ToolConfirmTokenStore(StringRedisTemplate redis,
                                 ConfigCacheHolder configCacheHolder) {
        this.redis = redis;
        this.configCacheHolder = configCacheHolder;
    }

    
    public ToolConfirmTicket issue(long toolId) {
        long ttl = ttlSeconds();
        byte[] buf = new byte[32];
        RANDOM.nextBytes(buf);
        String token = HexFormat.of().formatHex(buf);
        try {
            redis.opsForValue().set(KEY_PREFIX + token, String.valueOf(toolId),
                    Duration.ofSeconds(ttl));
        } catch (RuntimeException e) {
            log.warn("Confirm ticket issue failed (Redis unavailable) toolId={}: {}", toolId, e.getMessage());
            throw new ServiceException("The write confirmation service is temporarily unavailable: the confirm ticket"
                    + " for tool " + toolId + " could not be saved (cache service unreachable), so this write was"
                    + " stopped - start the action again later in the AI chat; if it keeps failing, ask your"
                    + " administrator to check the Redis cache service",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.confirm.issueUnavailable", toolId);
        }
        return new ToolConfirmTicket(token, ttl);
    }

    
    public void consume(String token, long toolId) {
        String bound;
        try {
            bound = redis.opsForValue().getAndDelete(KEY_PREFIX + token);
        } catch (RuntimeException e) {
            log.warn("Confirm ticket consume failed (Redis unavailable) toolId={}: {}", toolId, e.getMessage());
            throw new ServiceException("The write confirmation service is temporarily unavailable: the confirm ticket"
                    + " could not be verified (cache service unreachable), so this write was stopped - start the"
                    + " action again later in the AI chat; if it keeps failing, ask your administrator to check the"
                    + " Redis cache service",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.confirm.consumeUnavailable", toolId);
        }
        if (bound == null) {
            throw new ServiceException("The write confirm ticket is invalid or expired - the tool runs only after"
                    + " manual confirmation: start the action again in the AI chat panel and confirm on the"
                    + " new card",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.confirm.invalid");
        }
        if (!String.valueOf(toolId).equals(bound)) {
            throw new ServiceException("The write confirm ticket does not match this tool (execution refused) -"
                    + " the ticket was issued for another tool or the tool definition changed: start the action"
                    + " again in the AI chat panel and confirm on the newly shown card",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("tool.confirm.mismatch");
        }
    }

    
    long ttlSeconds() {
        String raw = configCacheHolder.get(TTL_KEY);
        return TtlSecondsPolicy.resolve(raw, DEFAULT_TTL_SECONDS);
    }
}
