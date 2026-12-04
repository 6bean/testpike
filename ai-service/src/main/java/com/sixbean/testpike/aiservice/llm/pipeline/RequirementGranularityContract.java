package com.sixbean.testpike.aiservice.llm.pipeline;

import java.util.List;

/**
 * Single source for the output-granularity clause block.
 * <p>
 * Diagnosis: recall-type faces dug every numbered sentence into its own item
 * (the exhaustive-recall fix against the pinned-7 habit), so control-list
 * inputs produced existence statements ("the login page offers button X"),
 * field-length rules and document meta paragraphs as requirement points. In
 * the measured document set 4 of 81 items were pure control existence, 5 came
 * from the "purpose of this document" section, and 33 of 143 preview items in
 * the other set were document-structure or field-level statements — the human
 * reviewer discarded 136 of 143, which means the recall was fine and the
 * granularity layer was missing.
 * <p>
 * Two clause sets:
 * <ul>
 *   <li>{@link Face#REQUIREMENT} (document requirement extraction) carries the
 *   five-way split — business behaviour / rule constraint / non-functional
 *   constraint yield requirement points, while UI elements and data-item
 *   definitions move to the asset layer and meta paragraphs yield nothing —
 *   plus the atomic criterion and the pending-placeholder guard.</li>
 *   <li>Every other face (contract extraction, question generation, scenario
 *   enumeration, mock drafting, dictionary drafting) trims the split, which is
 *   specific to requirement points, and keeps the atomic criterion and the
 *   pending guard: those faces produce other artifact kinds but the same
 *   "one item = one judgement, no placeholder text" contract.</li>
 * </ul>
 * Consumers append {@link #block(Face)} while keeping their own role and
 * input-isolation paragraphs verbatim (R40: this text exists once in the
 * repository). {@link #fingerprint(Face)} returns the per-face cache tag so
 * editing one face never reuses items produced under another.
 */
public final class RequirementGranularityContract {

    /** The six LLM faces that consume output-granularity wording. */
    public enum Face {
        /** Document requirement extraction — full clause set. */
        REQUIREMENT,
        /** Interface contract extraction. */
        CONTRACT,
        /** Judge question generation. */
        QUESTION,
        /** Scenario enumeration. */
        SCENARIO,
        /** Mock draft generation. */
        MOCK,
        /** DDL dictionary drafting. */
        DICTIONARY
    }

    /** Five-way split: three artifact classes yield items, two move to the asset layer, meta yields nothing. */
    public static final String CLAUSE_FIVE_WAY_SPLIT =
            "产出只收业务行为、规则约束、非功能约束三类需求点；界面元素（「某页提供某控件」类存在与文案陈述）"
                    + "与数据项定义（字段长度、字段字典）属资产层素材（元素库与字段字典），不单独立需求点，"
                    + "控件名与元素标识作为锚挂到它支撑的行为条目上；编写目的、术语表、文档信息表类元信息段落不产需求点；";

    /** One item = one judgement; acceptance length window keeps the item readable and complete. */
    public static final String CLAUSE_ATOMIC_JUDGEMENT =
            "每条须能读成「当……时，系统应……」且只含一个判定句，验收标准 40~300 字，超窗即拆条或补全；";

    /** Placeholder wording must not occupy the acceptance field — mark the gap and let review handle it. */
    public static final String CLAUSE_PENDING_NOT_STORED =
            "验收标准禁写「待确认」「原文未给出」类占位语：条件缺失时写明缺什么并把 confidence 置为 0.4 以下，交复核处理。";

    /** Clause set for the requirement face, in contract order. */
    public static final List<String> REQUIREMENT_CLAUSES = List.of(
            CLAUSE_FIVE_WAY_SPLIT,
            CLAUSE_ATOMIC_JUDGEMENT,
            CLAUSE_PENDING_NOT_STORED);

    /** Clause set for every other face: the split is requirement-specific, the rest is shared. */
    public static final List<String> SHARED_CLAUSES = List.of(
            CLAUSE_ATOMIC_JUDGEMENT,
            CLAUSE_PENDING_NOT_STORED);

    private static final String HEADER = "【产出粒度】";

    private RequirementGranularityContract() {
    }

    /** The paragraph a face appends to its system prompt. */
    public static String block(Face face) {
        return HEADER + String.join("", clauses(face));
    }

    /** Clause list a face carries — the trimming table lives here, not at the call sites. */
    public static List<String> clauses(Face face) {
        return face == Face.REQUIREMENT ? REQUIREMENT_CLAUSES : SHARED_CLAUSES;
    }

    /** Enabled → the prompt grows by exactly the block; disabled → byte-identical input. */
    public static String appendTo(String prompt, Face face, boolean enabled) {
        return enabled ? prompt + block(face) : prompt;
    }

    /** Prompt-face cache tag for one face (12 hex chars, same width as the recall tag). */
    public static String fingerprint(Face face) {
        return ExhaustiveRecallDirectives.fingerprint(block(face));
    }
}
