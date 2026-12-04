package com.sixbean.testpike.admin.judge.api.dto;

import java.util.List;


public record EvalPublishSample(String input, String expected, List<String> referenceDocs,
                                String source, Integer sensitive, String genBatch) {

    /** Compatibility form for doors that predate variant lineage. */
    public EvalPublishSample(String input, String expected, List<String> referenceDocs,
                             String source, Integer sensitive) {
        this(input, expected, referenceDocs, source, sensitive, null);
    }
}
