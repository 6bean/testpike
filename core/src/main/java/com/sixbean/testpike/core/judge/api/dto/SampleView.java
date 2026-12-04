package com.sixbean.testpike.core.judge.api.dto;

import java.util.List;


public record SampleView(Long id, String setName, Integer version, String snapshotDigest,
                         String input, String expected, List<String> referenceDocs,
                         String source, Integer sensitive, Long createdBy, String createdAt,
                         String genBatch) {

    /** Compatibility form predating the variant-lineage column. */
    public SampleView(Long id, String setName, Integer version, String snapshotDigest,
                      String input, String expected, List<String> referenceDocs,
                      String source, Integer sensitive, Long createdBy, String createdAt) {
        this(id, setName, version, snapshotDigest, input, expected, referenceDocs,
                source, sensitive, createdBy, createdAt, null);
    }
}
