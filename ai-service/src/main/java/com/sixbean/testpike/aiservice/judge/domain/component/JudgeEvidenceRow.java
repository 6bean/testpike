package com.sixbean.testpike.aiservice.judge.domain.component;

/**
 * One evidence row of a decomposed verdict: an atomic sub-question, the judge's
 * answer, the verbatim anchor quoted from the evaluated material, and whether the
 * anchor was actually found there (ungrounded rows never contribute to a score).
 */
public record JudgeEvidenceRow(String dimension, String question, String answer,
                               String anchor, boolean grounded) {

    /** Serialized row shape carried to the record store; keys double as JSON fields. */
    public java.util.Map<String, Object> toMap() {
        java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("dimension", dimension);
        row.put("question", question);
        row.put("answer", answer);
        row.put("anchor", anchor);
        row.put("grounded", grounded);
        return row;
    }
}
