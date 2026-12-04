package com.sixbean.testpike.core.mock.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.support.RefusalGuidanceAssertions.assertThreeElements;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 contract for the R63 three-element refusal wording of the mock runtime
 * doors (recording box, hit promotion, hit-ledger landing, LLM fallback
 * store). Every sentence must echo the offending value, quote an on-screen
 * repair entry label, and carry an action word — the same shape the
 * error-guidance gate checks mechanically, pinned here without booting
 * infrastructure.
 */
class MockRuntimeRefusalsL2Test {

    @Test
    void refusesRecordingOnSpaceThatIsNotPublished() {
        assertThreeElements(MockRuntimeRefusals.recordingSpaceNotPublished(42L), "42");
    }

    @Test
    void refusesBlankRecordingTarget() {
        assertThreeElements(MockRuntimeRefusals.recordingTargetBlank());
    }

    @Test
    void echoesIllegalRecordingTarget() {
        assertThreeElements(MockRuntimeRefusals.recordingTargetIllegal("svc.local"), "svc.local");
    }

    @Test
    void refusesSecondOpenBoxOnSameSpace() {
        assertThreeElements(MockRuntimeRefusals.recordingBoxAlreadyOpen(7L), "7");
    }

    @Test
    void refusesSealingASealedBox() {
        assertThreeElements(MockRuntimeRefusals.recordingBoxAlreadySealed(9L, "stopped"), "9", "stopped");
    }

    @Test
    void refusesGhostRecordingBox() {
        assertThreeElements(MockRuntimeRefusals.recordingBoxMissing(11L, BizErrorCode.NOT_FOUND), "11");
    }

    @Test
    void refusesPromotionAcrossSpaces() {
        assertThreeElements(MockRuntimeRefusals.hitSpaceMismatch(1L, 2L, 3L), "1", "2", "3");
    }

    @Test
    void refusesPromotionWithoutRecordedResponse() {
        assertThreeElements(MockRuntimeRefusals.hitNoResponseToPromote(5L), "5");
    }

    @Test
    void refusesPromotionOfCleanedHit() {
        assertThreeElements(MockRuntimeRefusals.hitRowMissing(6L), "6");
    }

    @Test
    void refusesHitLedgerWithoutSpaceKey() {
        assertThreeElements(MockRuntimeRefusals.hitLedgerSpaceKeyBlank());
    }

    @Test
    void refusesHitLedgerWithUnknownSpaceKey() {
        assertThreeElements(MockRuntimeRefusals.hitLedgerSpaceKeyUnknown("ghost-api"), "ghost-api");
    }

    @Test
    void refusesFallbackStoreWithoutSpaceId() {
        assertThreeElements(MockRuntimeRefusals.fallbackSpaceIdMissing());
    }

    @Test
    void refusesFallbackStoreWithIllegalStatus() {
        assertThreeElements(MockRuntimeRefusals.fallbackStatusOutOfRange(999), "999");
    }

    @Test
    void refusesFallbackStoreWithNullBody() {
        assertThreeElements(MockRuntimeRefusals.fallbackBodyNull());
    }

    @Test
    void refusesFallbackStoreWhenSnapshotUnserializable() {
        assertThreeElements(MockRuntimeRefusals.fallbackSnapshotUnserializable("reference cycle"), "reference cycle");
    }

    @Test
    void namesBothFallbackSwitchKeysWhenGateClosed() {
        ServiceException master = MockRuntimeRefusals.fallbackGateClosed("Mock module AI master switch", "ai.mock.enabled");
        ServiceException sub = MockRuntimeRefusals.fallbackGateClosed("application-point switch \"llm-fallback\"", "ai.mock.llm-fallback");
        assertThreeElements(master, "ai.mock.enabled");
        assertThreeElements(sub, "ai.mock.llm-fallback");
        assertTrue(master.getMessage().contains("Mock module AI master switch"));
        assertTrue(sub.getMessage().contains("llm-fallback"));
    }
}
