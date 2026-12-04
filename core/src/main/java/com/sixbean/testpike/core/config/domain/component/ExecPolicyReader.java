package com.sixbean.testpike.core.config.domain.component;

import com.sixbean.testpike.core.config.api.dto.AssertionPerturbPolicy;
import com.sixbean.testpike.core.executor.domain.component.ProdBlacklistGuard;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * / {@code exec.net-assert.enabled} / {@code sql.assert.timeout-seconds}
 *
 */
@Component
public class ExecPolicyReader {

    public static final String KEY_ALLOW_HOSTS = "exec.http.allow-hosts";
    public static final String KEY_TIMEOUT_SECONDS = "exec.http.timeout-seconds";
    public static final String KEY_NET_ASSERT_ENABLED = "exec.net-assert.enabled";
 
    public static final String KEY_SQL_ASSERT_TIMEOUT = "sql.assert.timeout-seconds";
    public static final String KEY_SQL_ASSERT_INTERVAL = "sql.assert.interval-ms";
 
    public static final String KEY_SQL_MAX_ROWS = "sql.max-rows";
 
    public static final String KEY_CONSOLE_ASSERT_MODE = "exec.console-assert.mode";

 
    public static final int DEFAULT_TIMEOUT_SECONDS = 10;
    public static final int DEFAULT_NET_ASSERT_ENABLED = 1;
    public static final int DEFAULT_SQL_ASSERT_TIMEOUT_SECONDS = 30;
    public static final int DEFAULT_SQL_ASSERT_INTERVAL_MS = 2000;
    public static final int DEFAULT_SQL_MAX_ROWS = 1000;
 
    public static final String DEFAULT_CONSOLE_ASSERT_MODE = "fail";

    // Assertion-validity probe channel (mutation check replay segment): platform-
    // side planning posture, read fresh every round so tuning hot-updates.
    public static final String KEY_PERTURB_ENABLED = "exec.perturb.enabled";
    public static final String KEY_PERTURB_SAMPLE_RATE = "exec.perturb.sample-rate";
    public static final String KEY_PERTURB_FAMILIES = "exec.perturb.families";
    public static final String KEY_PERTURB_BATCH_MAX = "exec.perturb.batch-max";
    public static final int DEFAULT_PERTURB_SAMPLE_RATE = 100;
    public static final int DEFAULT_PERTURB_BATCH_MAX = 20;

    private final SystemConfigReader configReader;
    private final ProdBlacklistGuard prodBlacklistGuard;

    public ExecPolicyReader(SystemConfigReader configReader,
                            ProdBlacklistGuard prodBlacklistGuard) {
        this.configReader = configReader;
        this.prodBlacklistGuard = prodBlacklistGuard;
    }

    
    public Map<String, Object> toClaimPayload() {
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("allowHosts", configReader.getString(KEY_ALLOW_HOSTS, ""));
        policy.put("denyHosts", prodBlacklistGuard.patterns().stream()
                .collect(Collectors.joining(",")));
        policy.put("timeoutSeconds", configReader.getInt(KEY_TIMEOUT_SECONDS, DEFAULT_TIMEOUT_SECONDS));
        policy.put("netAssertEnabled", configReader.getInt(KEY_NET_ASSERT_ENABLED, DEFAULT_NET_ASSERT_ENABLED));
        policy.put("sqlAssertTimeoutSeconds",
                configReader.getInt(KEY_SQL_ASSERT_TIMEOUT, DEFAULT_SQL_ASSERT_TIMEOUT_SECONDS));
        policy.put("sqlAssertIntervalMs",
                configReader.getInt(KEY_SQL_ASSERT_INTERVAL, DEFAULT_SQL_ASSERT_INTERVAL_MS));
        policy.put("sqlMaxRows", configReader.getInt(KEY_SQL_MAX_ROWS, DEFAULT_SQL_MAX_ROWS));
        policy.put("consoleAssertMode",
                configReader.getString(KEY_CONSOLE_ASSERT_MODE, DEFAULT_CONSOLE_ASSERT_MODE));
        return policy;
    }

    /**
     * Mutation-check probe planning posture: master switch, sampling share
     * (percent, out-of-range or unparsable values fall back to 100), the
     * family allow-list (blank = all open) and the per-round task ceiling
     * (zero or below falls back to 20 so a dirty row never floods or stalls
     * the exec queue).
     */
    public AssertionPerturbPolicy assertionPerturbPolicy() {
        boolean enabled = configReader.getBoolean(KEY_PERTURB_ENABLED, true);
        int rate = configReader.getInt(KEY_PERTURB_SAMPLE_RATE, DEFAULT_PERTURB_SAMPLE_RATE);
        if (rate < 0 || rate > 100) {
            rate = DEFAULT_PERTURB_SAMPLE_RATE;
        }
        Set<String> families = Arrays.stream(
                        configReader.getString(KEY_PERTURB_FAMILIES, "").split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        int batchMax = configReader.getInt(KEY_PERTURB_BATCH_MAX, DEFAULT_PERTURB_BATCH_MAX);
        if (batchMax <= 0) {
            batchMax = DEFAULT_PERTURB_BATCH_MAX;
        }
        return new AssertionPerturbPolicy(enabled, rate, families, batchMax);
    }
}
