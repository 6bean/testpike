package com.sixbean.testpike.aiservice.gen.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * WE batch S5 : folds the CONFIRMED rows of the page element
 * library into the stage-2 (steps-gen) prompt so the model references what
 * the team already verified instead of inventing a fresh — possibly worse —
 * locator for the same element.
 * <p>Chain = K8 gate ai.gen.ledger-summary.enabled (factory ON: an absent row
 * keeps the summary as the default stage-2 link, only an explicit 0/false
 * restores the legacy bytes) → row cap from ai.gen.ledger-summary.max-rows
 * (factory 60, clamp 1..500 mirrored server-side by the core prompt-summary
 * door) → character budget ai.gen.ledger-summary.max-chars (factory 1800;
 * over budget drops whole rows and appends one honest truncation line —
 * never a half row, never silent).
 * <p>The prototype-image extension folds candidates (state 0 rows the save
 * door registered from requirement
 * prototypes): a second hot gate ai.gen.ledger-summary.prototype-candidates.enabled
 * (factory ON, absent row keeps candidates folded; explicit 0 restores the
 * pre-B2 request bytes — no prototypeLimit segment at all), a separate row cap
 * ai.gen.ledger-summary.prototype-candidates.max-rows (factory 20, clamp
 * 1..200) and one honest anchor block rendered after the confirmed body:
 * every candidate row carries the literal unmeasured wording, and the rule
 * line demands the same wording inside any step that cites a candidate
 * (checked by the FidelityGate sibling, promoted away once a real run verifies
 * the anchor). Candidate names parse back through {@link
 * #prototypeCandidateNames(String)} — single source, never a second regex.
 * <p>fail-soft contract (PageInspectBridge/DdlDictBridge same base path):
 * any read failure = empty segment + WARN, the generation chain never stops.
 * <p>Discipline: computed once per task before the deliberation ring and
 * reused by every round (AP-6 stable bytes, inspectSegment discipline) — the
 * ordering tie-break (confidence DESC, id ASC) lives on the core read
 * side so the same ledger always renders the same bytes (prompt-cache
 * economy, prefix discipline).
 */
@Component
public class WebElementLedgerSummaryBridge {

    private static final Logger log = LoggerFactory.getLogger(WebElementLedgerSummaryBridge.class);

    /** K8 hot gate: an absent row keeps the summary as the default stage-2
     * link (factory ON); only an explicit 0/false restores the legacy bytes. */
    public static final String KEY_ENABLED = "ai.gen.ledger-summary.enabled";
    /** Row cap (shares the core door's 1..500 clamp — the intersection wins). */
    public static final String KEY_MAX_ROWS = "ai.gen.ledger-summary.max-rows";
    /** Row-body character budget: over budget drops whole rows and appends
     * one honest truncation line — never a half row, never silent. */
    public static final String KEY_MAX_CHARS = "ai.gen.ledger-summary.max-chars";

    /** Factory-ON gate for folding prototype-image candidates:
     * an absent row keeps candidates folded; only an explicit 0/false removes
     * the prototypeLimit request segment and the candidate block. */
    public static final String KEY_PROTO_ENABLED =
            "ai.gen.ledger-summary.prototype-candidates.enabled";
    /** Candidate row cap, clamped 1..200 together with the core door. */
    public static final String KEY_PROTO_MAX_ROWS =
            "ai.gen.ledger-summary.prototype-candidates.max-rows";

    public static final int DEFAULT_MAX_ROWS = 60;
    public static final int DEFAULT_MAX_CHARS = 1800;
    public static final int DEFAULT_PROTO_MAX_ROWS = 20;

    /** Segment title anchor (assertion surface, shared by template/built-in paths). */
    public static final String SEGMENT_ANCHOR = "本项目页面元素库已确认元素：";

    /** Honest title anchor of the prototype-candidate block. */
    public static final String PROTO_SEGMENT_ANCHOR =
            "本项目页面元素库原型图候选元素（未实测，来源原型图非现场测绘）：";

    /** Wording the candidate rows and the mark checker agree on (one literal). */
    /** Shared single source with the core save-door backfill (one literal, two consumers). */
    static final String UNMEASURED_MARK =
            com.sixbean.testpike.common.webelement.PrototypeHonestyMarks.UNMEASURED_MARK;

    private static final String REFERENCE_INSTRUCTION =
            "引用优先规则：动作 target 命中上述元素时必须写引用形态 target 为 {{ELEM:元素名}}"
                    + "（执行期由平台按元素库锚序解析，改版修一处全引用方受益）；"
                    + "仅当清单确无该元素才允许自造内联定位符，自造锚会作为待确认候选入册。\n";

    private static final String PROTO_RULE =
            "引用候选规则：动作 target 引用上述候选元素时仍写 {{ELEM:元素名}}，且步骤描述必须带「"
                    + UNMEASURED_MARK + "」字面；该元素被真实执行命中并晋升为已确认元素后方可摘除标注。\n";

    /** Row-name capture for the candidate block: dash bullet + bracketed name. */
    private static final Pattern PROTO_ROW_NAME = Pattern.compile("(?m)^- 「([^」]+)」");

    private final CoreGateway coreGateway;
    private final ObjectMapper objectMapper;

    public WebElementLedgerSummaryBridge(CoreGateway coreGateway, ObjectMapper objectMapper) {
        this.coreGateway = coreGateway;
        this.objectMapper = objectMapper;
    }

    /**
     * Assemble the summary segment (whole chain fail-soft: gate off / empty
     * ledger / door failure = "" and the generation prompt keeps its bytes).
     *
     * @return segment text (title anchor + confirmed rows + reference-first
     *         line, then the candidate block when folding is on); gate off or
     *         no confirmed elements = ""
     */
    public String summarySegment(long projectId, long taskId) {
        if (!SysConfigBooleans.parse(coreGateway.getSysConfig(KEY_ENABLED), true)) {
            return "";
        }
        int maxRows = intConfig(KEY_MAX_ROWS, DEFAULT_MAX_ROWS, 1, 500);
        int maxChars = intConfig(KEY_MAX_CHARS, DEFAULT_MAX_CHARS, 200, 8000);
        boolean protoOn = SysConfigBooleans.parse(
                coreGateway.getSysConfig(KEY_PROTO_ENABLED), true);
        int protoLimit = protoOn
                ? intConfig(KEY_PROTO_MAX_ROWS, DEFAULT_PROTO_MAX_ROWS, 1, 200)
                : 0;
        List<Map<String, Object>> rows;
        try {
            rows = coreGateway.getLedgerPromptSummary(projectId, null, maxRows, protoLimit);
        } catch (Exception e) {
            log.warn("page element ledger summary read failed (fail-soft, generation not blocked) projectId={} taskId={}: {}",
                    projectId, taskId, e.getMessage());
            return "";
        }
        if (rows == null || rows.isEmpty()) {
            return "";
        }
        // Defensive row caps: the core door already clamps both blocks, but a
        // drifted or hand-rolled answer must never widen the prompt budget and
        // candidates never render when the folding gate is off.
        List<Map<String, Object>> confirmed = new ArrayList<>();
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object state = row.get("state");
            if (state != null && "0".equals(String.valueOf(state))) {
                if (candidates.size() < protoLimit) {
                    candidates.add(row);
                }
            } else if (confirmed.size() < maxRows) {
                confirmed.add(row);
            }
        }
        StringBuilder body = new StringBuilder();
        int rendered = 0;
        for (Map<String, Object> row : confirmed) {
            String line = renderRow(row, false);
            if (line == null) {
                continue;
            }
            if (body.length() + line.length() > maxChars) {
                body.append("-（其余 ").append(confirmed.size() - rendered)
                        .append(" 条超出注入预算，已截断）\n");
                break;
            }
            body.append(line);
            rendered++;
        }
        // A fresh picture project has no confirmed ledger rows yet, so the
        // prototype block must stand on its own: the earlier gate that
        // required at least one confirmed row made the candidate plane
        // unreachable exactly when the booking doors had just filled it.
        // Legacy bytes stay byte-identical whenever no candidate renders.
        String segment = rendered == 0
                ? ""
                : SEGMENT_ANCHOR + "\n" + body + REFERENCE_INSTRUCTION;
        StringBuilder proto = new StringBuilder();
        int protoRendered = 0;
        for (Map<String, Object> row : candidates) {
            String line = renderRow(row, true);
            if (line == null) {
                continue;
            }
            if (segment.length() + PROTO_SEGMENT_ANCHOR.length() + 1
                    + proto.length() + line.length() > maxChars) {
                proto.append("-（其余 ").append(candidates.size() - protoRendered)
                        .append(" 条原型候选超出注入预算，已截断）\n");
                break;
            }
            proto.append(line);
            protoRendered++;
        }
        if (protoRendered > 0) {
            segment += PROTO_SEGMENT_ANCHOR + "\n" + proto + PROTO_RULE;
        }
        if (segment.isEmpty()) {
            return "";
        }
        log.info("ledger prompt summary injected projectId={} taskId={}"
                        + " confirmed={}/{} prototypeCandidates={}/{} segmentChars={}",
                projectId, taskId, rendered, confirmed.size(), protoRendered,
                candidates.size(), segment.length());
        return segment;
    }

    /**
     * Candidate element names inside the prototype block — the single parser
     * the fidelity unmeasured-mark checker consumes (R40, no second regex).
     * A legacy segment without the candidate block yields the empty list.
     */
    public static List<String> prototypeCandidateNames(String segment) {
        if (segment == null || segment.isBlank()) {
            return List.of();
        }
        int start = segment.indexOf(PROTO_SEGMENT_ANCHOR);
        if (start < 0) {
            return List.of();
        }
        Matcher matcher = PROTO_ROW_NAME
                .matcher(segment.substring(start + PROTO_SEGMENT_ANCHOR.length()));
        List<String> names = new ArrayList<>();
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    /** One human-readable row: - 「name」(page pageKey) primary anchor + alternates. */
    @SuppressWarnings("unchecked")
    private String renderRow(Map<String, Object> row, boolean unmeasured) {
        Object rawName = row.get("name");
        Object rawAnchors = row.get("anchors");
        if (rawName == null || !(rawAnchors instanceof List)) {
            return null;
        }
        StringBuilder locators = new StringBuilder();
        for (Object item : (List<Object>) rawAnchors) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<String, Object> anchor = (Map<String, Object>) item;
            Object type = anchor.get("type");
            Object value = anchor.get("value");
            if (type == null || value == null) {
                continue;
            }
            locators.append(locators.isEmpty() ? "主锚 " : ", ").append(type).append('=').append(value);
            if (locators.length() > 120) {
                locators.append(" …");
                break;
            }
        }
        if (locators.isEmpty()) {
            return null;
        }
        Object pageKey = row.get("pageKey");
        return "- 「" + rawName + "」" + (pageKey == null ? "" : "（页 " + pageKey + "）")
                + locators + (unmeasured ? "（" + UNMEASURED_MARK + "）" : "") + "\n";
    }

    /** K8 integer read via the shared reader (single source across bridges). */
    private int intConfig(String key, int fallback, int low, int high) {
        return IntegerConfigReader.read(key, fallback, low, high, () -> coreGateway.getSysConfig(key));
    }
}
