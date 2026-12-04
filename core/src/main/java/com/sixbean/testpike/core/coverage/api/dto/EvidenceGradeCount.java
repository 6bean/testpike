package com.sixbean.testpike.core.coverage.api.dto;

/**
 * Column count for one evidence grade inside the current case-column scope of
 * the coverage matrix. Grades follow the tp_test_case.evidence_grade domain:
 * 0 = no evidence, 1 = off-site self-report, 2 = off-site attested evidence,
 * 3 = platform re-proof.
 */
public record EvidenceGradeCount(int grade, long caseCount) {
}
