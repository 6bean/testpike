package com.sixbean.testpike.core.judge.api.dto;

import java.util.List;


public record SampleInput(String input, String expected, List<String> referenceDocs,
                          String source, Integer sensitive, String genBatch) {

    /**
     * Compatibility form for hand-authored and raised rows: no generation
     * lineage, so rollback doors can never touch them. Variant expansion
     * carries the batch id through the six-arg form.
     */
    public SampleInput(String input, String expected, List<String> referenceDocs,
                       String source, Integer sensitive) {
        this(input, expected, referenceDocs, source, sensitive, null);
    }
}
