package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineItem;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineWatchView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Change-watch watermark on the golden pipeline axis :
 * the fingerprint of the three replay inputs (released prompt-template rows,
 * the project's effective model route, the platform build stamp) decides
 * whether the last recorded pipeline verdict is still current. A verdict whose
 * stored digest equals the live fingerprint means nothing changed since the
 * replay; any change of the inputs — here proven by landing a released
 * template row — turns the need back on. Runs on the real slot DB (strict
 * testing: no mocks); rows tagged ut-watch-domain are removed per case
 * (R37: factory tables are never truncated).
 */
@SpringBootTest(classes = CoreApplication.class)
class GoldenPipelineChangeWatchTest {

    private static final String DOMAIN = "ut-watch-domain";
    private static final String PIPELINE = "ut-watch-pipeline";
    private static final String PACK = "ut-watch-pack";

    @Autowired
    private GoldenPipelineChangeWatch watch;

    @Autowired
    private GoldenDriftGate gate;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM tp_ai_golden_drift_verdict WHERE template_domain = ?", DOMAIN);
        jdbc.update("DELETE FROM tp_prompt_template WHERE domain = ?", DOMAIN);
    }

    @Test
    void fingerprintIsStableSha256() {
        String first = watch.fingerprint(DOMAIN, 0L);
        String second = watch.fingerprint(DOMAIN, 0L);
        assertEquals(64, first.length());
        assertTrue(first.chars().allMatch(c -> "0123456789abcdef".indexOf(c) >= 0));
        assertEquals(first, second);
    }

    @Test
    void freshDomainNeedsReplayWithNoWatermark() {
        GoldenPipelineWatchView view = watch.watch(0L, DOMAIN, PIPELINE);
        assertTrue(view.needsReplay());
        assertNull(view.lastReplayDigest());
        assertEquals(watch.fingerprint(DOMAIN, 0L), view.currentFingerprint());
    }

    @Test
    void verdictAtCurrentFingerprintClearsTheNeed() {
        String fp = watch.fingerprint(DOMAIN, 0L);
        recordVerdict(fp);
        GoldenPipelineWatchView view = watch.watch(0L, DOMAIN, PIPELINE);
        assertFalse(view.needsReplay());
        assertEquals(fp, view.lastReplayDigest());
    }

    @Test
    void verdictAtStaleFingerprintStillNeedsReplay() {
        recordVerdict("b".repeat(64));
        GoldenPipelineWatchView view = watch.watch(0L, DOMAIN, PIPELINE);
        assertTrue(view.needsReplay());
        assertEquals("b".repeat(64), view.lastReplayDigest());
    }

    @Test
    void releasedTemplateChangeMovesTheFingerprint() {
        String before = watch.fingerprint(DOMAIN, 0L);
        jdbc.update("INSERT INTO tp_prompt_template (name, domain, version, content, status) "
                + "VALUES (?, ?, 1, 'watch fixture body', 2)", "ut-watch-prompt", DOMAIN);
        String after = watch.fingerprint(DOMAIN, 0L);
        assertNotEquals(before, after);
    }

    /** One passing replay landed on the shared ledger with the given digest. */
    private void recordVerdict(String snapshotDigest) {
        gate.recordPipelineComparison(DOMAIN, PIPELINE, "baseline", "ablation-candidate",
                PACK, 1, snapshotDigest,
                List.of("golden-title-a"),
                List.of(new GoldenPipelineItem("golden-title-a", true)),
                "watch test replay");
    }
}
