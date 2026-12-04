package com.sixbean.testpike.aiservice.vision.domain.component;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Live-database proof of the vision material archive: the bytes a face sent are
 * read back byte for byte, a payload over the size budget keeps only an honest
 * marker row, the per-target row cap keeps the newest rows, and the retention
 * sweep removes expired payloads.
 */
@SpringBootTest
class VisionMaterialArchiveTest {

    private static final String TARGET_PREFIX = "vision-material-it-";
    private static final String FEATURE = "visual-locate";
    private static final String TARGET_TYPE = "execution-failure";
    private static final String MIME = "image/png";

    @Autowired
    private VisionMaterialArchive archive;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearRows() {
        jdbcTemplate.update("DELETE FROM tp_vision_material WHERE target_id LIKE ?",
                TARGET_PREFIX + "%");
    }

    private String newTarget() {
        return TARGET_PREFIX + UUID.randomUUID();
    }

    private static VisionMaterialArchive.Policy policy(int maxBytes, int retentionDays, int maxPerTarget) {
        return new VisionMaterialArchive.Policy(maxBytes, retentionDays, maxPerTarget);
    }

    @Test
    void archivedPayloadReadsBackByteForByte() {
        String targetId = newTarget();
        byte[] payload = new byte[512];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i % 251);
        }

        long id = archive.archive(FEATURE, TARGET_TYPE, targetId, MIME, payload,
                policy(8192, 30, 20));

        assertTrue(id > 0L, "an archived payload must answer its row id");
        Optional<VisionMaterialArchive.ArchivedMaterial> loaded = archive.load(id);
        assertTrue(loaded.isPresent(), "the archived payload must be readable");
        assertFalse(loaded.get().truncated());
        assertEquals(MIME, loaded.get().mime());
        assertEquals(VisionRunRecorder.digest(payload), loaded.get().digest());
        assertArrayEquals(payload, loaded.get().bytes(),
                "compressed storage must give back the exact bytes the model saw");
    }

    @Test
    void payloadOverBudgetKeepsOnlyAMarkerRow() {
        String targetId = newTarget();
        byte[] payload = new byte[100];

        long id = archive.archive(FEATURE, TARGET_TYPE, targetId, MIME, payload,
                policy(16, 30, 20));

        assertTrue(id > 0L, "an over-budget payload still leaves a marker row");
        Optional<VisionMaterialArchive.ArchivedMaterial> loaded = archive.load(id);
        assertTrue(loaded.isPresent());
        assertTrue(loaded.get().truncated(), "over-budget rows must be marked truncated");
        assertEquals(0, loaded.get().bytes().length, "no bytes are kept over the budget");
        Integer storedBytes = jdbcTemplate.queryForObject(
                "SELECT stored_bytes FROM tp_vision_material WHERE id = ?", Integer.class, id);
        assertNull(storedBytes, "a marker row stores no payload");
        Integer payloadBytes = jdbcTemplate.queryForObject(
                "SELECT payload_bytes FROM tp_vision_material WHERE id = ?", Integer.class, id);
        assertEquals(100, payloadBytes, "the marker row names the real payload size");
    }

    @Test
    void perTargetRowCapKeepsNewestRows() {
        String targetId = newTarget();
        byte[] payload = new byte[64];

        long first = archive.archive(FEATURE, TARGET_TYPE, targetId, MIME, payload, policy(8192, 30, 2));
        long second = archive.archive(FEATURE, TARGET_TYPE, targetId, MIME, payload, policy(8192, 30, 2));
        long third = archive.archive(FEATURE, TARGET_TYPE, targetId, MIME, payload, policy(8192, 30, 2));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(1) FROM tp_vision_material WHERE target_id = ?", Integer.class, targetId);
        assertNotNull(rows);
        assertEquals(2, rows, "the per-target cap keeps only the newest rows");
        assertTrue(archive.load(first).isEmpty(), "the oldest row is the one removed");
        assertTrue(archive.load(second).isPresent());
        assertTrue(archive.load(third).isPresent());
    }

    @Test
    void retentionSweepRemovesExpiredPayloads() {
        String targetId = newTarget();
        byte[] payload = new byte[32];

        long id = archive.archive(FEATURE, TARGET_TYPE, targetId, MIME, payload, policy(8192, 1, 20));
        assertTrue(archive.load(id).isPresent());

        int removed = archive.expireBefore(Instant.now().plus(2, ChronoUnit.DAYS));

        assertTrue(removed >= 1, "the sweep must report the rows it removed");
        assertTrue(archive.load(id).isEmpty(), "an expired payload is no longer readable");
    }

    @Test
    void unknownRowIdAnswersNoMaterial() {
        assertTrue(archive.load(0L).isEmpty());
        assertTrue(archive.load(-1L).isEmpty());
    }
}
