package com.sixbean.testpike.core.batch.domain.component;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * Insecure-TLS exit gate after the R87-A switch retirement: the ban on
 * certificate-skipping execution environments in exit batches is unconditional,
 * so no system-config value can widen or silence it any more.
 */
class BatchInsecureTlsGateTest {

    @Test
    void test_insecure_mode_always_blocks_launch() {
        assertTrue(BatchPrecheckSupport.rejectInsecureTls("insecure"));
    }

    @Test
    void test_absent_or_verified_modes_never_blocked() {
        assertFalse(BatchPrecheckSupport.rejectInsecureTls(null));
        assertFalse(BatchPrecheckSupport.rejectInsecureTls("strict"));
        assertFalse(BatchPrecheckSupport.rejectInsecureTls("custom_ca"));
        // invalid tier values normalize to strict conservatively (never blocked)
        assertFalse(BatchPrecheckSupport.rejectInsecureTls("weird"));
    }

    @Test
    void test_block_message_names_env_and_fix_path_without_dead_switch() {
        String msg = BatchPrecheckSupport.insecureBlockMessage("测试环境A"); // no-cjk-keep: business fixture name
        assertTrue(msg.contains("测试环境A"), msg); // no-cjk-keep: on-screen copy assertion
        assertTrue(msg.contains("跳过证书校验"), msg); // no-cjk-keep: on-screen copy assertion
        assertFalse(msg.contains("tls.exit-plan.reject-insecure"), msg);
    }
}
