package com.sixbean.testpike.admin.judge.api.dto;


public record GenerationBatchView(String genBatch, String setName, Integer version,
                                  int sampleCount) {
}
