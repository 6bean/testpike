package com.sixbean.testpike.aiservice.judge.domain.component;

/**
 * Rubric verdict template selector. A rubric snapshot either scores dimensions
 * directly (default) or asks the judge to decompose each assertion into atomic
 * sub-questions that must each carry a verbatim anchor.
 */
public final class JudgeRubricTemplate {

    /** Key inside the rubric snapshot selecting the judging template. */
    public static final String TEMPLATE_KEY = "verdictTemplate";

    /** Judging template: assertion decomposition with a per-sub-question evidence table. */
    public static final String DECOMPOSED_EVIDENCE = "decomposed-evidence";

    private JudgeRubricTemplate() {
    }

    public static boolean decomposed(java.util.Map<String, Object> rubricSnapshot) {
        if (rubricSnapshot == null) {
            return false;
        }
        Object template = rubricSnapshot.get(TEMPLATE_KEY);
        return template != null && DECOMPOSED_EVIDENCE.equalsIgnoreCase(String.valueOf(template).trim());
    }
}
