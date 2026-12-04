package com.sixbean.testpike.core.mock.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.support.RefusalGuidanceAssertions.assertThreeElements;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * L2 contract for the keyed refusal wording of the Mock space lifecycle doors
 * (state transitions, TTL intake, routing-key uniqueness, snapshot lookup,
 * retire/delete reference blocks, optimistic lock, project/environment gates).
 *
 * <p>Every sentence must echo the offending value, quote an on-screen repair
 * entry and carry an action word (R63), and every refusal must travel with its
 * stable dictionary key so the frontend can render the caller's language —
 * the dictionary side of that promise is pinned by the frontend contract
 * suite, this test pins the backend side.
 */
class MockSpaceRefusalsKeyTest {

    @Test
    void refusesUnpublishWithKey() {
        ServiceException e = MockSpaceRefusals.transitionUnpublish();
        assertThreeElements(e);
        assertEquals("mock.space.transition_unpublish", e.getMessageKey());
        assertEquals(0, e.getParams().length);
    }

    @Test
    void refusesReviveWithKey() {
        ServiceException e = MockSpaceRefusals.transitionRevive();
        assertThreeElements(e);
        assertEquals("mock.space.transition_revive", e.getMessageKey());
    }

    @Test
    void refusesDraftRetireWithKey() {
        ServiceException e = MockSpaceRefusals.transitionDraftRetire();
        assertThreeElements(e);
        assertEquals("mock.space.transition_draft_retire", e.getMessageKey());
    }

    @Test
    void refusesUnsupportedEdgeEchoingBothStatuses() {
        ServiceException e = MockSpaceRefusals.transitionUnsupported(1, 0);
        assertThreeElements(e, "1", "0");
        assertEquals("mock.space.transition_unsupported", e.getMessageKey());
        assertEquals(2, e.getParams().length);
    }

    @Test
    void refusesTtlEchoingReceivedValue() {
        ServiceException e = MockSpaceRefusals.ttlOutOfRange(9000);
        assertThreeElements(e, "9000");
        assertEquals("mock.space.ttl_out_of_range", e.getMessageKey());
        assertEquals(9000, e.getParams()[0]);
    }

    @Test
    void refusesDuplicateRoutingKeyEchoingValue() {
        ServiceException e = MockSpaceRefusals.spaceKeyTaken("order-api");
        assertThreeElements(e, "order-api");
        assertEquals("mock.space.key_taken", e.getMessageKey());
        assertEquals("order-api", e.getParams()[0]);
    }

    @Test
    void refusesSnapshotWithoutKey() {
        ServiceException e = MockSpaceRefusals.snapshotKeyMissing();
        assertThreeElements(e);
        assertEquals("mock.space.snapshot_key_missing", e.getMessageKey());
    }

    @Test
    void refusesSnapshotForUnknownSpaceEchoingKey() {
        ServiceException e = MockSpaceRefusals.snapshotSpaceMissing("ghost-key");
        assertThreeElements(e, "ghost-key");
        assertEquals("mock.space.snapshot_space_missing", e.getMessageKey());
    }

    @Test
    void refusesRetireNamingEachReferenceCount() {
        ServiceException e = MockSpaceRefusals.retireBlocked(new MockSpaceReferences(2, 3, 1));
        assertThreeElements(e, "2", "3", "1");
        assertEquals("mock.space.retire_blocked", e.getMessageKey());
        assertEquals(3, e.getParams().length);
    }

    @Test
    void refusesDeleteNamingEachReferenceCount() {
        ServiceException e = MockSpaceRefusals.deleteBlocked(new MockSpaceReferences(1, 0, 4));
        assertThreeElements(e, "1", "4");
        assertEquals("mock.space.delete_blocked", e.getMessageKey());
        assertEquals(3, e.getParams().length);
        assertEquals(0, e.getParams()[1]);
    }

    @Test
    void refusesStaleVersionEchoingExpectedValue() {
        ServiceException e = MockSpaceRefusals.versionConflict(7);
        assertThreeElements(e, "7");
        assertEquals("mock.space.version_conflict", e.getMessageKey());
        assertEquals(7, e.getParams()[0]);
    }

    @Test
    void refusesDeleteOfServedSpace() {
        ServiceException e = MockSpaceRefusals.deleteNotDraft();
        assertThreeElements(e);
        assertEquals("mock.space.delete_not_draft", e.getMessageKey());
    }

    @Test
    void refusesGhostSpace() {
        ServiceException e = MockSpaceRefusals.spaceMissing();
        assertThreeElements(e);
        assertEquals("mock.space.missing", e.getMessageKey());
    }

    @Test
    void refusesCreateWithoutProject() {
        ServiceException e = MockSpaceRefusals.projectMissing();
        assertThreeElements(e);
        assertEquals("mock.space.project_missing", e.getMessageKey());
    }

    @Test
    void refusesForeignEnvironment() {
        ServiceException e = MockSpaceRefusals.envMissing();
        assertThreeElements(e);
        assertEquals("mock.space.env_missing", e.getMessageKey());
    }

    @Test
    void refusesProductionEnvironment() {
        ServiceException e = MockSpaceRefusals.envProduction();
        assertThreeElements(e);
        assertEquals("mock.space.env_production", e.getMessageKey());
    }

    @Test
    void refusesSnapshotWithoutDigest() {
        ServiceException e = MockSpaceRefusals.sha256Unavailable();
        assertThreeElements(e);
        assertNotNull(e.getMessageKey());
        assertEquals("mock.space.sha256_unavailable", e.getMessageKey());
    }

    @Test
    void referenceRecordExposesCountsAndLines() {
        MockSpaceReferences none = new MockSpaceReferences(0, 0, 0);
        assertEquals(false, none.blocking());
        assertEquals("", none.summary());

        MockSpaceReferences some = new MockSpaceReferences(3, 2, 1);
        assertEquals(true, some.blocking());
        assertEquals(3, some.blockerLines().size());
        assertEquals(3, some.openRecordings());
        assertEquals(2, some.boundCases());
        assertEquals(1, some.enabledSuites());
    }
}
