package com.sixbean.testpike.aiservice.gen.domain.component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Single source for the step-body wording contract and its landing cleaner.
 * <p>
 * Diagnosis (live project 201037, 354 steps): 53 step descriptions carried
 * internal narration such as evidence clauses, traceability markers and
 * ledger codes ({@code doc:9085}, {@code chunkIds=[148470]},
 * {@code requirementId=23524}). Those belong to the anchor field, not to the
 * wording a tester reads or an executor replays, so they were mixed into the
 * action text and could never be judged machine-side.
 * <p>
 * Two consumers, one wording home (R40):
 * <ul>
 *   <li>{@link #BLOCK} is appended to the stage-1 generation prompt so new
 *   runs stop producing the pattern.</li>
 *   <li>{@link #clean(String)} runs at the landing point so any residue that
 *   the model still emits is stripped and reported instead of persisted.</li>
 * </ul>
 * The cleaner never empties a step: a description that is nothing but
 * metadata keeps its original bytes and is flagged {@code relaxed} for the
 * accounting scan.
 */
public final class StepBodyContract {

    /** Prompt clause: one action or one judgement, anchors carry the evidence. */
    public static final String BLOCK =
            "步骤正文只写用户可见的一个动作或一个可判定期望；禁写内部说明语（依据、来源、覆盖说明、说明性括注）"
                    + "与簿记码（doc:编号、chunkId、需求号、storyId、requirementId）；证据与来源写锚字段，不进正文；"
                    + "缺定位资产时写「需先测绘」，禁自造选择器。";

    private static final int MIN_BODY_CHARS = 6;

    private static final Pattern LEDGER_CODE = Pattern.compile(
            "doc\\s*:\\s*\\d+"
                    + "|chunkIds?\\s*=\\s*\\[[^\\]]*\\]"
                    + "|chunk\\s?\\d{3,}"
                    + "|requirementId\\s*=\\s*\\d+"
                    + "|storyId\\s*=\\s*\\d+"
                    + "|\\[C\\d+\\]"
                    + "|需求\\s*(?:id|号|点号)?\\s*[=＝:：]?\\s*\\d{3,}");

    private static final Pattern EVIDENCE_PAREN = Pattern.compile(
            "[（(][^（）()]*?(?:依据|来源|覆盖验收标准|用于界定|注[:：]|说明[:：]|doc\\s*:|chunkIds?\\s*=|storyId\\s*=|requirementId\\s*=)"
                    + "[^（）()]*[）)]");

    private static final Pattern EVIDENCE_TAIL = Pattern.compile(
            "[；;，,]?\\s*依据\\s*[：:][^；;。]*");

    private static final Pattern EVIDENCE_BRACKET_REF = Pattern.compile(
            "[；;，,]?\\s*依据\\s*\\[[^\\]]*\\][^。；;]*");

    private static final Pattern NOTE_CLAUSE = Pattern.compile(
            "[；;。]?\\s*(?:注|说明)\\s*[：:][^。；;]*");

    private StepBodyContract() {
        // Static contract: no state, no injection.
    }

    /**
     * Clean one step description.
     *
     * @param description raw model output
     * @return cleaned body plus the ledger codes moved out of it; {@code relaxed}
     *         is true when the input was all metadata and the original bytes
     *         were kept on purpose
     */
    public static CleanResult clean(String description) {
        if (description == null || description.isBlank()) {
            return new CleanResult(description == null ? "" : description, List.of(), false);
        }
        List<String> codes = codesOf(description);
        String text = EVIDENCE_PAREN.matcher(description).replaceAll("");
        text = EVIDENCE_BRACKET_REF.matcher(text).replaceAll("");
        text = EVIDENCE_TAIL.matcher(text).replaceAll("");
        text = NOTE_CLAUSE.matcher(text).replaceAll("");
        text = LEDGER_CODE.matcher(text).replaceAll("");
        text = tidy(text);
        if (text.isBlank() || text.length() < MIN_BODY_CHARS) {
            return new CleanResult(description, codes, true);
        }
        return new CleanResult(text, codes, false);
    }

    /** Ledger codes carried by one description (empty list = clean text). */
    public static List<String> codesOf(String description) {
        if (description == null || description.isBlank()) {
            return List.of();
        }
        List<String> codes = new ArrayList<>();
        Matcher matcher = LEDGER_CODE.matcher(description);
        while (matcher.find()) {
            codes.add(normalize(matcher.group().trim()));
        }
        return codes;
    }

    private static String normalize(String token) {
        if (token.startsWith("需求") || token.startsWith("requirementId")) {
            Matcher digits = Pattern.compile("\\d+").matcher(token);
            return digits.find() ? "requirement=" + digits.group() : token;
        }
        return token;
    }

    private static String tidy(String text) {
        String out = text.replace("（）", "").replace("()", "")
                .replaceAll("[ \\t]{2,}", " ")
                .replaceAll("，\\s*。", "。")
                .replaceAll("([，,；;]){2,}", "$1")
                .trim();
        while (!out.isEmpty() && "，,；;、:：".indexOf(out.charAt(out.length() - 1)) >= 0) {
            out = out.substring(0, out.length() - 1).trim();
        }
        return out;
    }

    /** Cleaned body plus the codes that left it. */
    public record CleanResult(String body, List<String> relocatedCodes, boolean relaxed) {
    }
}
