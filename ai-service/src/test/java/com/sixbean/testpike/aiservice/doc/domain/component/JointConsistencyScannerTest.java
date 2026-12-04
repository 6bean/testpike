package com.sixbean.testpike.aiservice.doc.domain.component;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Joint-run consistency scan over a document-set roster: two member
 * documents may assert different numeric acceptance rules under the same
 * normalised title, and single items may hide non-testable wording. The
 * scanner books cross-document numeric conflicts onto the SAME per-run
 * fold ledger seam (no second ledger table), marks the surviving item with
 * a conflict key, and marks untestable wording hits with an ambiguity key.
 * A clean roster must stay byte-for-byte identical to the plain fold face
 * (no new keys anywhere, zero drift).
 */
class JointConsistencyScannerTest {

    private static Map<String, Object> anchor(long documentId, long chunkId, String evidence) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("documentId", documentId);
        entry.put("chunkIds", new ArrayList<>(List.of(chunkId)));
        entry.put("evidence", evidence);
        return entry;
    }

    private static Map<String, Object> item(String title, String acceptance,
                                            List<Map<String, Object>> anchors) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", title);
        row.put("acceptanceCriteria", acceptance);
        row.put("evidence", acceptance);
        if (anchors != null) {
            row.put("anchorSources", anchors);
        }
        return row;
    }

    @Test
    void crossDocumentNumericConflictIsBookedAndMarked() {
        Map<String, Object> first = item("登录响应", "登录响应时间不超过5秒",
                List.of(anchor(11, 101, "登录响应时间不超过5秒")));
        Map<String, Object> second = item("登录响应", "登录响应时间不超过20秒",
                List.of(anchor(12, 102, "登录响应时间不超过20秒")));
        List<Map<String, Object>> roster = new ArrayList<>(List.of(first, second));
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        JointConsistencyScanner scanner = new JointConsistencyScanner(null);
        scanner.bookCrossDocumentConflicts(roster, fold);
        List<Map<String, Object>> folded = fold.fold(roster);
        scanner.markItems(folded);

        assertEquals(1, scanner.conflictCards().size());
        Map<String, Object> card = scanner.conflictCards().get(0);
        assertEquals("登录响应", card.get("title"));
        assertEquals(List.of(11L, 12L), card.get("documentIds"));

        assertEquals(1, folded.size());
        Object marked = folded.get(0).get("conflict");
        assertTrue(marked instanceof List<?> list && list.size() == 1,
                "survivor row must carry the conflict key with the booked card");

        Map<String, Object> ledger = fold.ledger();
        assertEquals(1, ledger.get("conflicts"));
        assertTrue(ledger.get("conflictCards") instanceof List<?> cards && cards.size() == 1,
                "the conflict account rides the fold ledger seam");
    }

    @Test
    void sameDocumentRowsNeverBookAConflict() {
        Map<String, Object> first = item("导出耗时", "导出不超过3分钟",
                List.of(anchor(21, 201, "导出不超过3分钟")));
        Map<String, Object> second = item("导出耗时", "导出不超过30分钟",
                List.of(anchor(21, 202, "导出不超过30分钟")));
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        JointConsistencyScanner scanner = new JointConsistencyScanner(null);
        scanner.bookCrossDocumentConflicts(List.of(first, second), fold);
        assertTrue(scanner.conflictCards().isEmpty(),
                "two rows of the same member document stay an editorial overlap, not a conflict");
    }

    @Test
    void differentThresholdFamiliesNeverBookAConflict() {
        Map<String, Object> upper = item("容量", "列表不超过200条",
                List.of(anchor(31, 301, "列表不超过200条")));
        Map<String, Object> lower = item("容量", "列表不少于200条",
                List.of(anchor(32, 302, "列表不少于200条")));
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        JointConsistencyScanner scanner = new JointConsistencyScanner(null);
        scanner.bookCrossDocumentConflicts(List.of(upper, lower), fold);
        assertTrue(scanner.conflictCards().isEmpty(),
                "matching bounds from two documents are complementary rules, not a clash");
    }

    @Test
    void ambiguityWordsMarkTitleAndAcceptanceHits() {
        Map<String, Object> row = item("整体体验", "界面要友好，加载要快速",
                List.of(anchor(41, 401, "界面要友好")));
        JointConsistencyScanner scanner = new JointConsistencyScanner("友好,快速");
        scanner.markItems(List.of(row));
        Object hits = row.get("ambiguity");
        assertTrue(hits instanceof List<?> list && list.contains("友好") && list.contains("快速"),
                "each matched word lands on the item for the one-click rewrite card");
    }

    @Test
    void blankVocabularyFallsBackToTheFactoryDefaultList() {
        Map<String, Object> row = item("报表导出", "导出要尽量及时",
                List.of(anchor(51, 501, "导出要尽量及时")));
        JointConsistencyScanner scanner = new JointConsistencyScanner("  ");
        scanner.markItems(List.of(row));
        Object hits = row.get("ambiguity");
        assertTrue(hits instanceof List<?> list && !list.isEmpty(),
                "an empty hot-reload value must fall back to the shipped default wording list");
    }

    @Test
    void chapterTailGroupsRowsWhoseTitleEmbedsTheDocumentName() {
        // Live joint-extraction shape: the Map round bakes the member
        // document name and the numeric bound into the item title, so two
        // rows naming the SAME entity never share a title yet their chapter
        // breadcrumb ends on the same tail segment. Pairing must follow the
        // entity (chapter tail), not the decorated title.
        Map<String, Object> first = item(
                "验证订单服务规范甲下订单支付超时时长不超过15分钟",
                "订单支付超时时长不超过15分钟",
                List.of(anchor(71, 701, "订单支付超时时长不超过15分钟")));
        first.put("chapter", "订单服务规范甲p1 > 订单支付超时");
        Map<String, Object> second = item(
                "验证订单服务规范乙下订单支付超时时长不超过45分钟",
                "订单支付超时时长不超过45分钟",
                List.of(anchor(72, 702, "订单支付超时时长不超过45分钟")));
        second.put("chapter", "订单服务规范乙p1 > 订单支付超时");
        List<Map<String, Object>> roster = new ArrayList<>(List.of(first, second));
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        JointConsistencyScanner scanner = new JointConsistencyScanner(null);
        scanner.bookCrossDocumentConflicts(roster, fold);

        assertEquals(1, scanner.conflictCards().size(),
                "the same chapter tail is the same entity across member documents");
        List<Map<String, Object>> folded = fold.fold(roster);
        scanner.markItems(folded);
        for (Map<String, Object> row : folded) {
            Object marked = row.get("conflict");
            assertTrue(marked instanceof List<?> list && list.size() == 1,
                    "both clashing rows must carry the booked conflict card");
        }
    }

    @Test
    void differentChapterTailsNeverPairEvenUnderOneTitle() {
        // Guard the other direction: identical titles sitting in different
        // chapter tails describe different entities and must not be booked
        // as a clash just because the wording matches.
        Map<String, Object> pay = item(
                "支付超时", "订单支付超时时长不超过15分钟",
                List.of(anchor(81, 801, "订单支付超时时长不超过15分钟")));
        pay.put("chapter", "订单域 > 支付超时");
        Map<String, Object> refund = item(
                "支付超时", "退款到账时长不超过45分钟",
                List.of(anchor(82, 802, "退款到账时长不超过45分钟")));
        refund.put("chapter", "退款域 > 到账超时");
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        JointConsistencyScanner scanner = new JointConsistencyScanner(null);
        scanner.bookCrossDocumentConflicts(List.of(pay, refund), fold);
        assertTrue(scanner.conflictCards().isEmpty(),
                "different chapter tails are different entities, never a conflict");
    }

    @Test
    void numericBoundsScanTheDecoratedTitleAndEvidenceQuote() {
        // Live joint-run shape: the Map round bakes the bound into the
        // decorated title and rewrites the acceptance rule into prose with no
        // bound word left in it ("system must finish within 7 days"), while
        // the evidence quote keeps the member document's original sentence.
        // Reading the acceptance face alone booked zero cards on a real run.
        Map<String, Object> first = item(
                "订单支付超时判定不超过15分钟（e2e-jeA）",
                "当订单进入待支付状态后开始计时，系统应在 15 分钟内判定超时。",
                List.of(anchor(73, 703, "订单支付超时：不超过 15 分钟。")));
        first.put("evidence", "订单支付超时：不超过 15 分钟。");
        first.put("chapter", "订单服务规范甲p1 > 订单支付超时");
        Map<String, Object> second = item(
                "订单支付超时判定不超过45分钟（e2e-jeB）",
                "当订单进入待支付状态后开始计时，系统应在 45 分钟内判定超时。",
                List.of(anchor(74, 704, "订单支付超时：不超过 45 分钟。")));
        second.put("evidence", "订单支付超时：不超过 45 分钟。");
        second.put("chapter", "订单服务规范乙p1 > 订单支付超时");
        CrossDocumentItemFold fold = new CrossDocumentItemFold();
        JointConsistencyScanner scanner = new JointConsistencyScanner(null);
        scanner.bookCrossDocumentConflicts(new ArrayList<>(List.of(first, second)), fold);

        assertEquals(1, scanner.conflictCards().size(),
                "a bound carried by the decorated title and the evidence quote must still pair: "
                        + scanner.conflictCards());
        Object clash = scanner.conflictCards().get(0).get("clash");
        assertTrue(clash instanceof List<?> faces && faces.size() == 2,
                "the card keeps one face per member document");
    }

    @Test
    void repeatedBoundAcrossFacesBooksOneCardOnly() {
        // Title, acceptance and evidence may all repeat the same bound; the
        // pair must still book exactly one card instead of one per face.
        Map<String, Object> first = item("超时不超过15分钟", "超时不超过15分钟",
                List.of(anchor(75, 705, "超时：不超过15分钟")));
        first.put("evidence", "超时：不超过15分钟");
        first.put("chapter", "订单域 > 支付超时");
        Map<String, Object> second = item("超时不超过45分钟", "超时不超过45分钟",
                List.of(anchor(76, 706, "超时：不超过45分钟")));
        second.put("evidence", "超时：不超过45分钟");
        second.put("chapter", "退款域 > 支付超时");
        JointConsistencyScanner scanner = new JointConsistencyScanner(null);
        scanner.bookCrossDocumentConflicts(
                new ArrayList<>(List.of(first, second)), new CrossDocumentItemFold());
        assertEquals(1, scanner.conflictCards().size(),
                "the same bound repeated on three faces must not multiply the card");
    }

    @Test
    void ambiguityWordsAlsoScanTheSourceEvidenceQuote() {
        // Live joint-run shape: the Map round paraphrases the title and
        // acceptance wording, so a non-testable word that only exists in
        // the member document's original sentence survives on the row's
        // evidence quote. Ambiguity is a property of the source wording,
        // not of the model rewriting, so the scan face must read it too.
        Map<String, Object> row = item("订单处理时效", "订单在24小时内处理完成",
                List.of(anchor(91, 901, "订单应尽快处理完成")));
        row.put("evidence", "订单应尽快处理完成");
        JointConsistencyScanner scanner = new JointConsistencyScanner("尽快,及时");
        scanner.markItems(List.of(row));
        Object hits = row.get("ambiguity");
        assertTrue(hits instanceof List<?> list && list.contains("尽快"),
                "a wording carried only by the evidence quote must still be marked");
    }

    @Test
    void fullyCleanRowGrowsNoAmbiguityKey() {
        Map<String, Object> row = item("密码规则", "密码长度不少于8位",
                List.of(anchor(92, 902, "密码长度不少于8位")));
        row.put("evidence", "密码长度不少于8位");
        JointConsistencyScanner scanner = new JointConsistencyScanner("尽快,及时");
        scanner.markItems(List.of(row));
        assertFalse(row.containsKey("ambiguity"),
                "a row clean on every scanned face must stay untouched");
    }

    @Test
    void cleanRosterKeepsThePlainFoldFaceByteIdentical() {
        Map<String, Object> first = item("密码规则", "密码长度不少于8位",
                List.of(anchor(61, 601, "密码长度不少于8位")));
        Map<String, Object> second = item("会话超时", "会话30分钟以内自动登出",
                List.of(anchor(62, 602, "会话30分钟以内自动登出")));
        List<Map<String, Object>> roster = new ArrayList<>(List.of(first, second));

        CrossDocumentItemFold plain = new CrossDocumentItemFold();
        List<Map<String, Object>> plainFolded = plain.fold(roster);

        Map<String, Object> firstClone = item("密码规则", "密码长度不少于8位",
                List.of(anchor(61, 601, "密码长度不少于8位")));
        Map<String, Object> secondClone = item("会话超时", "会话30分钟以内自动登出",
                List.of(anchor(62, 602, "会话30分钟以内自动登出")));
        CrossDocumentItemFold scannedFold = new CrossDocumentItemFold();
        JointConsistencyScanner scanner = new JointConsistencyScanner(null);
        scanner.bookCrossDocumentConflicts(List.of(firstClone, secondClone), scannedFold);
        List<Map<String, Object>> scanned = scannedFold.fold(List.of(firstClone, secondClone));
        scanner.markItems(scanned);

        assertEquals(plainFolded, scanned,
                "a clean roster must not grow any key anywhere");
        assertEquals(plain.ledger(), scannedFold.ledger(),
                "the fold ledger face must stay identical while nothing was booked");
        assertFalse(scanned.get(0).containsKey("conflict"));
        assertFalse(scanned.get(0).containsKey("ambiguity"));
        assertNull(scanned.get(1).get("ambiguity"));
    }
}
