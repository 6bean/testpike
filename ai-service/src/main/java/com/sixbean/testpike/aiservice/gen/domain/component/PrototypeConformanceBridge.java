package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.common.webelement.PrototypeControlExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Prototype-conformance raw-material plane: where a requirement links
 * confirmed prototype cards AND the pages the generated steps visit have
 * field-verified ledger elements, fold both sides into one stage-2 segment —
 * component-list diff (prototype-only / measured-only, names copied verbatim),
 * field-validation hints and navigation hints — so the model produces
 * "prototype conformance" review-tagged cases that name the deviation down to the
 * element instead of writing a generic checklist.
 * <p>Baseline iron rule (inherited from the cross-doc generation red line):
 * only state=1 confirmed ledger rows are ever the measured baseline;
 * prototype-candidate rows are dropped defensively even if a drifted door
 * smuggles them in. The read itself already asks the confirmed-only door
 * shape (no prototypeLimit segment), so the request bytes stay identical to
 * the pre-candidate family shape (R40 single source:
 * {@link CoreGateway#getLedgerPromptSummary}).
 * <p>No measured mapping = the honest guidance segment: it names the missing
 * page mapping, the ledger menu and the survey entry (error-guidance
 * three-element contract: cause + repair path + hot key), and forbids the
 * model to invent a comparison. Any read failure degrades to the empty
 * segment (fail-soft, generation never blocks — same base path as
 * {@link PrototypeStepSummaryBridge} / {@link WebElementLedgerSummaryBridge}).
 * <p>Keys (factory posture ON so an installation with linked pictures and a
 * surveyed project works out of the box, R32): the enabled gate plus
 * top-cards / max-rows / max-chars budgets; whole blocks drop over budget
 * with one honest truncation line, never a half block.
 */
@Component
public class PrototypeConformanceBridge {

    private static final Logger log = LoggerFactory.getLogger(PrototypeConformanceBridge.class);

    /** Hot gate: explicit 0/false removes the whole conformance plane. */
    public static final String KEY_ENABLED = "ai.gen.prototype-conformance.enabled"; // screen-key
    /** Requirement-linked cards admitted to the comparison (confirmed only). */
    public static final String KEY_TOP_CARDS = "ai.gen.prototype-conformance.top-cards"; // screen-key
    /** Confirmed ledger rows read for the measured side. */
    public static final String KEY_MAX_ROWS = "ai.gen.prototype-conformance.max-rows"; // screen-key
    /** Segment character budget: over-budget page blocks drop whole. */
    public static final String KEY_MAX_CHARS = "ai.gen.prototype-conformance.max-chars"; // screen-key

    public static final int DEFAULT_TOP_CARDS = 3;
    public static final int DEFAULT_MAX_ROWS = 40;
    public static final int DEFAULT_MAX_CHARS = 1600;

    /** Segment title anchor (assertion surface). */
    public static final String SEGMENT_ANCHOR = "原型符合性核对原料："; // no-cjk-keep: prompt corpus
    /** Title anchor of the honest no-mapping guidance segment. */
    public static final String GUIDANCE_ANCHOR = "原型符合性核对暂缺实测映射："; // no-cjk-keep: prompt corpus

    /** Card lines carrying field-validation hints (family two). */
    private static final String[] VALIDATION_KEYS = { // no-cjk-keep: prompt corpus
            "校验", "必填", "格式", "至少", "至多", "上限", "下限", "不得", "提示", "范围", "长度"}; // no-cjk-keep: prompt corpus
    /** Card lines carrying navigation hints (family three). */
    private static final String[] NAV_KEYS = {"导航", "菜单", "入口", "跳转", "返回", "面包屑"}; // no-cjk-keep: prompt corpus

    /** Honest note: the ledger has no per-page navigation edges, only reachability. */
    private static final String NAV_NOTE = "（实测侧暂无逐页导航边账，仅核对页面可达性）"; // no-cjk-keep: prompt corpus

    private final CoreGateway coreGateway;

    public PrototypeConformanceBridge(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    /**
     * Assemble the conformance raw-material segment. Fail-soft whole chain:
     * null anchor / gate off / no linked cards / any read failure = "" (the
     * stage-2 prompt keeps its legacy bytes). Cards present but no matched
     * measured page = the guidance segment (never silence, never invention).
     *
     * @param projectId   project the ledger read belongs to
     * @param requirementId requirement whose picture anchors are consulted
     * @param gotoPages   page identifiers the planned steps visit (raw urls
     *                    or template placeholders; matched against ledger
     *                    page keys by scheme-stripped containment, so plain
     *                    and folded shapes pair without duplicating the
     *                    core folding rules here)
     * @return segment text, "" for absent plane
     */
    public String conformanceSegment(Long projectId, Long requirementId,
                                     List<String> gotoPages, long taskId) {
        if (projectId == null || requirementId == null) {
            return "";
        }
        if (!SysConfigBooleans.parse(coreGateway.getSysConfig(KEY_ENABLED), true)) {
            return "";
        }
        int topCards = intConfig(KEY_TOP_CARDS, DEFAULT_TOP_CARDS, 1, 10);
        int maxRows = intConfig(KEY_MAX_ROWS, DEFAULT_MAX_ROWS, 1, 200);
        int maxChars = intConfig(KEY_MAX_CHARS, DEFAULT_MAX_CHARS, 200, 8000);
        List<Map<String, Object>> cards;
        List<Map<String, Object>> rows;
        try {
            cards = coreGateway.requirementImageDigests(requirementId, topCards);
            if (cards == null || cards.isEmpty()) {
                return "";
            }
            rows = coreGateway.getLedgerPromptSummary(projectId, null, maxRows, 0);
        } catch (Exception e) {
            log.warn("prototype conformance read failed (fail-soft, generation never blocks) "
                    + "requirementId={} taskId={}: {}", requirementId, taskId, e.getMessage());
            return "";
        }
        Map<String, List<Map<String, Object>>> byPage = confirmedByPage(rows);
        List<String> matched = matchPages(byPage.keySet(), gotoPages);
        if (matched.isEmpty()) {
            log.info("prototype conformance guidance requirementId={} taskId={} cards={}",
                    requirementId, taskId, cards.size());
            return guidanceSegment(cards.size());
        }
        Set<String> protoIds = new LinkedHashSet<>(
                PrototypeControlExtractor.identifiers(cardText(cards)));
        List<String> blocks = new ArrayList<>();
        for (String pageKey : matched) {
            blocks.add(renderPageBlock(pageKey, cards, protoIds, byPage.get(pageKey)));
        }
        String body = budgetJoin(blocks, maxChars);
        if (body.isEmpty()) {
            return "";
        }
        log.info("prototype conformance segment injected requirementId={} taskId={} "
                + "pages={}/{} segmentChars={}", requirementId, taskId,
                Math.min(blocks.size(), matched.size()), matched.size(), body.length());
        return SEGMENT_ANCHOR + "\n" + body + INSTRUCTION; // no-cjk-keep: prompt corpus
    }

    /** Group the door rows by page key, keeping only state=1 (absent = confirmed). */
    private static Map<String, List<Map<String, Object>>> confirmedByPage(
            List<Map<String, Object>> rows) {
        Map<String, List<Map<String, Object>>> byPage = new LinkedHashMap<>();
        if (rows == null) {
            return byPage;
        }
        for (Map<String, Object> row : rows) {
            Object state = row.get("state");
            if (state instanceof Number number && number.intValue() != 1) {
                continue;
            }
            Object pageKey = row.get("pageKey");
            if (pageKey == null || String.valueOf(pageKey).isBlank()) {
                continue;
            }
            byPage.computeIfAbsent(String.valueOf(pageKey), k -> new ArrayList<>()).add(row);
        }
        return byPage;
    }

    /**
     * Pair goto pages with ledger page keys. Matching is deliberately cheap:
     * scheme-stripped, lowercased, trailing-slash-trimmed containment either
     * way. The core folding (template segments) is NOT mirrored here — R40 —
     * so a raw concrete url still pairs with its folded key (host+path
     * prefix) while an exotic template mismatch degrades to the honest
     * guidance, never to a guessed pairing.
     */
    private static List<String> matchPages(Set<String> pageKeys, List<String> gotoPages) {
        List<String> matched = new ArrayList<>();
        if (gotoPages == null || pageKeys.isEmpty()) {
            return matched;
        }
        for (String rawGoto : gotoPages) {
            String gotoKey = normalizePage(rawGoto);
            if (gotoKey.isEmpty()) {
                continue;
            }
            for (String pageKey : pageKeys) {
                String key = normalizePage(pageKey);
                if (!key.isEmpty() && (key.equals(gotoKey) || gotoKey.contains(key)
                        || key.contains(gotoKey)) && !matched.contains(pageKey)) {
                    matched.add(pageKey);
                }
            }
        }
        return matched;
    }

    /** Scheme-stripped, lowercased, trailing-slash-trimmed page identity. */
    private static String normalizePage(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String out = raw.trim().toLowerCase(Locale.ROOT);
        int sep = out.indexOf("://");
        if (sep >= 0) {
            out = out.substring(sep + 3);
        }
        int query = out.indexOf('?');
        if (query >= 0) {
            out = out.substring(0, query);
        }
        while (out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    /** Concatenated card bodies, transcription fences stripped (shared shape). */
    private static String cardText(List<Map<String, Object>> cards) {
        StringBuilder out = new StringBuilder();
        for (Map<String, Object> card : cards) {
            Object summary = card.get("summary");
            if (summary != null) {
                out.append(PrototypeStepSummaryBridge.stripTranscriptionFence(
                        String.valueOf(summary))).append('\n');
            }
        }
        return out.toString();
    }

    /** One page block: component diff + field-validation + navigation material. */
    @SuppressWarnings("unchecked")
    private String renderPageBlock(String pageKey, List<Map<String, Object>> cards,
                                   Set<String> protoIds, List<Map<String, Object>> pageRows) {
        StringBuilder names = new StringBuilder();
        for (Map<String, Object> row : pageRows) {
            Object rawName = row.get("name");
            if (rawName != null) {
                names.append(String.valueOf(rawName).toLowerCase(Locale.ROOT)).append(' ');
            }
            Object rawAnchors = row.get("anchors");
            if (rawAnchors instanceof List<?> anchors) {
                for (Object item : anchors) {
                    if (item instanceof Map<?, ?> anchor && anchor.get("value") != null) {
                        names.append(String.valueOf(anchor.get("value")).toLowerCase(Locale.ROOT))
                                .append(' ');
                    }
                }
            }
        }
        String measuredSide = names.toString();
        String cardsLower = cardText(cards).toLowerCase(Locale.ROOT);
        List<String> onlyProto = new ArrayList<>();
        for (String id : protoIds) {
            if (!measuredSide.contains(id.toLowerCase(Locale.ROOT))) {
                onlyProto.add(id);
            }
        }
        List<String> onlyMeasured = new ArrayList<>();
        for (Map<String, Object> row : pageRows) {
            Object rawName = row.get("name");
            if (rawName == null) {
                continue;
            }
            String name = String.valueOf(rawName);
            if (!name.isBlank() && !cardsLower.contains(name.toLowerCase(Locale.ROOT))
                    && !onlyMeasured.contains(name)) {
                onlyMeasured.add(name);
            }
        }
        StringBuilder block = new StringBuilder();
        block.append("◆ 页面 ").append(pageKey).append('\n'); // no-cjk-keep: prompt corpus
        block.append("组件差异：\n"); // no-cjk-keep: prompt corpus
        block.append("- 仅原型：").append(onlyProto.isEmpty() ? "（无）" // no-cjk-keep: prompt corpus
                : String.join("、", onlyProto)).append('\n'); // no-cjk-keep: prompt corpus
        block.append("- 仅实测：").append(onlyMeasured.isEmpty() ? "（无）" // no-cjk-keep: prompt corpus
                : String.join("、", onlyMeasured)).append('\n'); // no-cjk-keep: prompt corpus
        block.append("字段校验原料：\n"); // no-cjk-keep: prompt corpus
        appendCardLines(block, cards, VALIDATION_KEYS);
        block.append("导航原料：\n").append(NAV_NOTE).append('\n'); // no-cjk-keep: prompt corpus
        appendCardLines(block, cards, NAV_KEYS);
        return block.toString();
    }

    /** Card body lines carrying any family keyword, prefixed by their picture anchor. */
    private static void appendCardLines(StringBuilder block, List<Map<String, Object>> cards,
                                        String[] keys) {
        int before = block.length();
        for (Map<String, Object> card : cards) {
            Object summary = card.get("summary");
            if (summary == null) {
                continue;
            }
            for (String line : PrototypeStepSummaryBridge.stripTranscriptionFence(
                    String.valueOf(summary)).split("\n")) {
                String trimmed = line.strip();
                if (trimmed.isEmpty()) {
                    continue;
                }
                for (String key : keys) {
                    if (trimmed.contains(key)) {
                        block.append("- 图#").append(card.get("imageId")).append(' ') // no-cjk-keep: prompt corpus
                                .append(trimmed).append('\n');
                        break;
                    }
                }
            }
        }
        if (block.length() == before) {
            block.append("- （原型卡未点名列项）\n"); // no-cjk-keep: prompt corpus
        }
    }

    /** Honest guidance when pictures are linked but no measured mapping exists. */
    private String guidanceSegment(int cardCount) {
        return GUIDANCE_ANCHOR + "\n" // no-cjk-keep: prompt corpus
                + "- 本需求已挂 " + cardCount + " 张原型图，但步骤所访问页面尚无已确认的页面元素实测映射；" // no-cjk-keep: prompt corpus
                + "禁止为这些页面编造符合性差异结论\n" // no-cjk-keep: prompt corpus
                + "- 补映射：左侧菜单「页面元素库」查看已有锚点账，" // no-cjk-keep: prompt corpus
                + "或在环境档案行点「测绘」发起整站测绘，实测确认后本段自动转为差异原料\n" // no-cjk-keep: prompt corpus
                + "- 本原料段由开关 " + KEY_ENABLED + " 控制，保存后立即生效\n"; // no-cjk-keep: prompt corpus
    }

    /** Whole-or-nothing budget join; over-budget tail blocks drop with one line. */
    private static String budgetJoin(List<String> blocks, int maxChars) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < blocks.size(); i++) {
            String block = blocks.get(i);
            if (out.length() + block.length() > maxChars) {
                out.append("-（其余 ").append(blocks.size() - i) // no-cjk-keep: prompt corpus
                        .append(" 个页面的符合性原料超出注入预算，已整段截断）\n"); // no-cjk-keep: prompt corpus
                break;
            }
            out.append(block);
        }
        return out.toString();
    }

    /** Generation instruction tail; keeps the review flow untouched (free tag). */
    private static final String INSTRUCTION = // no-cjk-keep: prompt corpus
            "请为上述页面生成「原型符合性」核对类用例：逐条核对仅原型/仅实测组件清单与字段校验提示，" // no-cjk-keep: prompt corpus
                    + "偏差点名到上述元素名称（照抄，不得改写称呼）；仅原型侧组件=核对被测页面是否缺失该组件，" // no-cjk-keep: prompt corpus
                    + "仅实测侧元素=核对页面是否超出原型范围；导航差异仅核对页面可达性，不得虚构导航边；" // no-cjk-keep: prompt corpus
                    + "此类用例须带「原型符合性」标签，走既有用例评审流。\n"; // no-cjk-keep: prompt corpus

    /** K8 integer read via the shared reader (single source across bridges). */
    private int intConfig(String key, int fallback, int low, int high) {
        return IntegerConfigReader.read(key, fallback, low, high, () -> coreGateway.getSysConfig(key));
    }
}
