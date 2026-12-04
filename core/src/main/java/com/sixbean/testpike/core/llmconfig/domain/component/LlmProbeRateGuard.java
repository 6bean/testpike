package com.sixbean.testpike.core.llmconfig.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;

/**
 * Per-operator per-minute budget for the draft-config trial run (
 * piece 2 guardrail, PasswordAttemptGuard Lua posture): one atomic
 * INCR + first-hit PEXPIRE over a 60s window, cap read hot from K8
 * llm.probe.max-per-minute (factory 6, clamped 1..60).
 * <p>This is a cost guardrail, not a security control, so a Redis outage
 * degrades to allow with one warn line (same posture as the password
 * attempt guard) instead of blocking the dialog's test button.
 */
@Component
public class LlmProbeRateGuard {

    /** K8 key for the cap; also the literal named in user-facing refusals (R63). */
    public static final String MAX_PER_MINUTE_KEY = "llm.probe.max-per-minute";
    static final int DEFAULT_LIMIT = 6;
    static final int MIN_LIMIT = 1;
    static final int MAX_LIMIT = 60;
    static final long WINDOW_MILLIS = 60_000L;

    private static final String KEY_PREFIX = "llm-probe:rate:";
    private static final Logger log = LoggerFactory.getLogger(LlmProbeRateGuard.class);

    private static final DefaultRedisScript<Long> ACQUIRE_SCRIPT = new DefaultRedisScript<>(
            "local count = redis.call('INCR', KEYS[1]) "
                    + "if count == 1 or redis.call('PTTL', KEYS[1]) < 0 then "
                    + "  redis.call('PEXPIRE', KEYS[1], ARGV[1]) "
                    + "end "
                    + "return count", Long.class);

    private final StringRedisTemplate redis;
    private final SystemConfigReader configReader;

    public LlmProbeRateGuard(StringRedisTemplate redis, SystemConfigReader configReader) {
        this.redis = redis;
        this.configReader = configReader;
    }

    /** Count this attempt; reject when the operator exceeded the minute budget. */
    public void acquire(Long operatorId) {
        int limit = limit();
        Long count;
        try {
            count = redis.execute(ACQUIRE_SCRIPT,
                    Collections.singletonList(KEY_PREFIX + (operatorId == null ? "anon" : operatorId)),
                    String.valueOf(WINDOW_MILLIS));
        } catch (RuntimeException e) {
            log.warn("llm-probe rate counter unreadable, degrading to allow: {}", e.getMessage());
            return;
        }
        if (count != null && count > limit) {
            throw new ServiceException("The trial-run budget of " + limit
                    + " probes per minute is exhausted for this operator — wait until the next "
                    + "minute and click test again; the budget is configurable on "
                    + "System Settings > Parameters as " + MAX_PER_MINUTE_KEY
                    + " (allowed range 1-60)", BizErrorCode.VALIDATION_ERROR);
        }
    }

    int limit() {
        int raw = configReader.getInt(MAX_PER_MINUTE_KEY, DEFAULT_LIMIT);
        return Math.max(MIN_LIMIT, Math.min(MAX_LIMIT, raw));
    }
}
