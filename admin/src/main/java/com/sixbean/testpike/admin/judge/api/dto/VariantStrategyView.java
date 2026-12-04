package com.sixbean.testpike.admin.judge.api.dto;

/**
 * Wire shape of one variant-expansion strategy row relayed from ai-service
 * (the registry itself lives in the ai-service catalog resource; this mirror
 * is transport only). {@code enabled} already carries the live switch verdict
 * the submit door will honor, and a closed model leg names its parameter key
 * so the dialog can point at the repair entry instead of hiding the row.
 */
public record VariantStrategyView(String code, String kind, String description,
                                  String enabledKey, boolean enabled) {
}
