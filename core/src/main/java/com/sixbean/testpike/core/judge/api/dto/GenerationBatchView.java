package com.sixbean.testpike.core.judge.api.dto;


public record GenerationBatchView(String genBatch, String setName, Integer version,
                                  int sampleCount) {
}
