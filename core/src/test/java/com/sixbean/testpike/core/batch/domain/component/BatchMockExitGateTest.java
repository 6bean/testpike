package com.sixbean.testpike.core.batch.domain.component;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exit-plan mock ban gate (ruling M-f / U-c, unconditional after the R87-A
 * switch retirement): a batch whose live members declare a mock space may not
 * launch, because simulated traffic must never masquerade as real-integration
 * evidence. A batch without mock-bound members launches untouched.
 */
class BatchMockExitGateTest {

    @Test
    void test_mock_bound_members_always_block_launch() {
        assertTrue(BatchPrecheckSupport.rejectMockBoundCases(1));
        assertTrue(BatchPrecheckSupport.rejectMockBoundCases(3));
        assertTrue(BatchPrecheckSupport.rejectMockBoundCases(2));
    }

    @Test
    void test_batches_without_mock_members_never_blocked() {
        assertFalse(BatchPrecheckSupport.rejectMockBoundCases(0));
        assertFalse(BatchPrecheckSupport.rejectMockBoundCases(-1));
    }

    @Test
    void test_block_message_names_count_and_fix_path_without_dead_switch() {
        String msg = BatchPrecheckSupport.mockBoundBlockMessage(2);
        assertTrue(msg.contains("2"), msg);
        assertFalse(msg.contains("mock.exit-plan.forbid"), msg);
        // U-c wording duty: tell the reader to run against the real integration
        assertTrue(msg.contains("真实"), msg); // no-cjk-keep: on-screen copy assertion
    }
}
