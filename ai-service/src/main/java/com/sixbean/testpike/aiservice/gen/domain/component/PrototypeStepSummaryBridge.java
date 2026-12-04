package com.sixbean.testpike.aiservice.gen.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigBooleans;
import com.sixbean.testpike.common.webelement.PrototypeControlExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Prototype-picture digest plane: folds the CONFIRMED prototype-picture summary cards
 * of one requirement into the stage-2 (steps-gen) prompt, so generated steps
 * reference what the prototypes actually show (page layout, controls,
 * field-validation hints) instead of inventing screens the product never
 * specified.
 * <p>Chain = K8 gate ai.gen.prototype-images.enabled (factory ON: an absent
 * row keeps the picture plane as the default stage-2 link, only an explicit
 * 0/false restores the legacy bytes) → card count from
 * ai.gen.prototype-images.top-k (factory 3, clamp 1..10) → character budget
 * ai.gen.prototype-images.max-chars (factory 1200; over budget drops whole
 * cards and appends one honest truncation line — never a half card, never
 * silent).
 * <p>Read side = the the requirement-anchored core door
 * {@code /internal/documents/image-digests/by-requirement} through
 * {@link CoreGateway#requirementImageDigests} — the single-source path for
 * requirement-anchored digests (R40; no second read route). Only ledger-
 * confirmed matches ever come back, so an unconfirmed candidate can't reach
 * the model.
 * <p>fail-soft contract (WebElementLedgerSummaryBridge/PageInspectBridge same
 * base path): a null requirement, an empty digest list or any read failure =
 * empty segment + WARN; the generation chain never stops.
 * <p>Discipline: computed once per task before the deliberation ring and
 * reused by every step-group pass (AP-6 stable bytes, same as the ledger
 * segment) — the ordering lives on the core read side so the same anchor
 * always renders the same bytes (prompt-cache economy).
 */
@Component
public class PrototypeStepSummaryBridge {

    private static final Logger log = LoggerFactory.getLogger(PrototypeStepSummaryBridge.class);

    /** K8 hot gate: an absent row keeps the picture plane as the default
     * stage-2 link (factory ON); only an explicit 0/false restores the
     * legacy bytes. */
    public static final String KEY_ENABLED = "ai.gen.prototype-images.enabled";
    /** Confirmed cards of one requirement admitted to the prompt. */
    public static final String KEY_TOP_K = "ai.gen.prototype-images.top-k";
    /** Card-body character budget: over budget drops whole cards and appends
     * one honest truncation line — never a half card, never silent. */
    public static final String KEY_MAX_CHARS = "ai.gen.prototype-images.max-chars";

    public static final int DEFAULT_TOP_K = 3;
    public static final int DEFAULT_MAX_CHARS = 1200;

    /** Segment title anchor (assertion surface, built-in branch tail only —
     * template-path contract slots stay untouched, the page-element summary shape). */
    public static final String SEGMENT_ANCHOR = "本需求关联的原型图摘要：";

    /** Title line of the reference-rules block appended after the cards; the
     * citation checker reads identifiers from the card region only, so this
     * marker delimits where the cards end (the rules example names a real
     * identifier and would otherwise fake a citation). */
    static final String REFERENCE_RULES_TITLE = "视觉参照规则：";

    private static String referenceInstruction(String exampleImageId) {
        return REFERENCE_RULES_TITLE + "步骤的 target 与 action 描述必须与上述原型页面结构、控件名称和字段校验提示对齐"
                + "（控件名/字段名/提示文案直接取自摘要卡，引用时必须标注来源 图#数字，"
                + "数字照抄该步骤所依据摘要卡头部的「图#」编号，不得照抄示例编号）；"
                + "摘要卡中字段/控件清单带独立控件标识的，步骤必须并列引用控件名称与该标识，"
                + "标识逐字抄写，不得只写改名后的语义称呼；"
                + "引用示例：摘要卡行「字段：loginUsername（必填）」→ 步骤写 "
                + "{\"action\":\"input\",\"target\":{\"css\":\"#loginUsername\",\"chain\":[\"css\"]},"
                + "\"description\":\"在控件 loginUsername 输入合法值（来源 图#" + exampleImageId + "）\"}，"
                + "标识同时出现在选择器与描述中；禁止只写「用户名输入框」这类语义称呼而丢失标识；"
                + "摘要未覆盖的控件与页面禁止虚构，无法确认的部分在步骤备注里点名缺原型图。\n";
    }

    /** Lines that put an ASCII identifier right after a field/control label
     * prefix and the other card shapes live in the shared
     * {@link PrototypeControlExtractor} (single source across the citation
     * checker and the prototype candidate ledger writer, R40). */

    private final CoreGateway coreGateway;
    private final ObjectMapper objectMapper;

    public PrototypeStepSummaryBridge(CoreGateway coreGateway, ObjectMapper objectMapper) {
        this.coreGateway = coreGateway;
        this.objectMapper = objectMapper;
    }

    /**
     * Assemble the picture segment (whole chain fail-soft: null requirement /
     * gate off / empty digests / door failure = "" and the generation prompt
     * keeps its bytes).
     *
     * @return segment text (title anchor + cards + reference-first line);
     *         gate off or no confirmed picture = ""
     */
    public String summarySegment(Long requirementId, long taskId) {
        if (requirementId == null) {
            return "";
        }
        if (!SysConfigBooleans.parse(coreGateway.getSysConfig(KEY_ENABLED), true)) {
            return "";
        }
        int topK = intConfig(KEY_TOP_K, DEFAULT_TOP_K, 1, 10);
        int maxChars = intConfig(KEY_MAX_CHARS, DEFAULT_MAX_CHARS, 200, 8000);
        List<Map<String, Object>> rows;
        try {
            rows = coreGateway.requirementImageDigests(requirementId, topK);
        } catch (Exception e) {
            log.warn("prototype digest read failed (fail-soft, generation never blocks) "
                    + "requirementId={} taskId={}: {}", requirementId, taskId, e.getMessage());
            return "";
        }
        if (rows == null || rows.isEmpty()) {
            return "";
        }
        // Defensive card cap: the core door already limits, but a drifted or
        // hand-rolled answer must never widen the prompt beyond the budget.
        rows = rows.subList(0, Math.min(rows.size(), topK));
        StringBuilder body = new StringBuilder();
        int rendered = 0;
        String firstRenderedImageId = null;
        for (Map<String, Object> row : rows) {
            String block = renderCard(row);
            if (block == null) {
                continue;
            }
            if (body.length() + block.length() > maxChars) {
                body.append("-（其余 ").append(rows.size() - rendered)
                        .append(" 张原型图摘要超出注入预算，已截断）\n");
                break;
            }
            body.append(block);
            if (firstRenderedImageId == null) {
                firstRenderedImageId = String.valueOf(row.get("imageId"));
            }
            rendered++;
        }
        if (rendered == 0) {
            return "";
        }
        log.info("prototype digest injected requirementId={} taskId={} cards={}/{} segmentChars={}",
                requirementId, taskId, rendered, rows.size(), body.length());
        return SEGMENT_ANCHOR + "\n" + body + referenceInstruction(firstRenderedImageId);
    }

    /** One readable digest card: a picture-reference header line plus summary body lines. */
    private String renderCard(Map<String, Object> row) {
        Object rawImageId = row.get("imageId");
        Object rawSummary = row.get("summary");
        if (rawImageId == null || rawSummary == null) {
            return null;
        }
        String summary = String.valueOf(rawSummary).strip();
        // The transcription channel wraps the digest in a markdown code fence;
        // those backticks are prompt waste and invite a fenced echo, so the
        // card ships clean body bytes.
        summary = stripTranscriptionFence(summary);
        if (summary.isEmpty()) {
            return null;
        }
        Object heading = row.get("anchorHeading");
        Object rawUrl = row.get("url");
        String url = rawUrl == null ? "" : String.valueOf(rawUrl).strip();
        return "- 图#" + rawImageId
                + (heading == null || String.valueOf(heading).isBlank()
                        ? "" : "（页面：" + heading + "）")
                + "\n" + summary
                // Piece A second half: the union door ships a view URL per
                // linked picture — echo it so the steps plane can cite the
                // picture itself. Rows without the key stay byte-identical.
                + (url.isEmpty() ? "" : "\n图片地址：" + url)
                + "\n";
    }

    /** K8 integer read via the shared reader (single source across bridges). */
    private int intConfig(String key, int fallback, int low, int high) {
        return IntegerConfigReader.read(key, fallback, low, high, () -> coreGateway.getSysConfig(key));
    }

    /**
     * Remove a leading markdown code-fence line (```lang) and a trailing fence
     * marker from a transcription body. Partial fences (opening without a
     * closing marker) are still cleaned; inner backticks never match the
     * line-anchored patterns and stay untouched.
     */
    static String stripTranscriptionFence(String summary) {
        String out = summary;
        if (out.startsWith("```")) {
            int firstLineEnd = out.indexOf('\n');
            out = firstLineEnd < 0 ? "" : out.substring(firstLineEnd + 1);
        }
        if (out.endsWith("```")) {
            out = out.substring(0, out.length() - 3);
        }
        return out.strip();
    }

    /**
     * Extract the control identifiers named by the CARD region of an
     * assembled segment (labeled id lines, ids in parentheses, camel-shaped
     * tokens; generic action words excluded — they appear in every draft and
     * would silence the checker). The appended reference-rules block never
     * counts: its worked example carries an identifier that would fake a
     * citation of its own. Pure text, no I/O — deterministic and unit-
     * testable; consumed by the fidelity gate's citation family (single
     * source across bridges, R40).
     *
     * @param segment output of {@link #summarySegment} (null/blank tolerated)
     * @return distinct identifiers in first-seen order, empty when the
     *         segment carries none
     */
    public static List<String> controlIdentifiers(String segment) {
        if (segment == null || segment.isBlank()) {
            return List.of();
        }
        int anchor = segment.indexOf(SEGMENT_ANCHOR);
        String cards = anchor < 0 ? segment : segment.substring(anchor + SEGMENT_ANCHOR.length());
        int rules = cards.indexOf(REFERENCE_RULES_TITLE);
        if (rules >= 0) {
            cards = cards.substring(0, rules);
        }
        return PrototypeControlExtractor.identifiers(cards);
    }
}
