package com.sixbean.testpike.common.evidence;

/**
 * Shared vocabulary for the case evidence-grade axis (tp_test_case.evidence_grade,
 * V552): 0 = no evidence (generated, never run), 1 = off-site self-report,
 * 2 = off-site attested evidence, 3 = platform re-proof passed.
 * <p>Single source for server-rendered planes (report exports, in-app messages)
 * so grade wording never forks per page; the browser plane reads the same four
 * names from its locale bundle. Unknown grades fall back to a numbered plain
 * label instead of throwing, so a widened axis in the future degrades honestly
 * in old readers rather than breaking export.
 */
public final class EvidenceGradeLabels {

    /** Lowest grade on the axis: generated without any run evidence. */
    public static final int MIN = 0;

    /** Highest grade on the axis: platform re-proof passed. */
    public static final int MAX = 3;

    private EvidenceGradeLabels() {
    }

    /** Display name for one grade value on the 0..3 axis. */
    public static String label(int grade) {
        return switch (grade) {
            case 0 -> "无证据";
            case 1 -> "站外自报";
            case 2 -> "站外实证";
            case 3 -> "平台复证";
            default -> "分级" + grade;
        };
    }
}
