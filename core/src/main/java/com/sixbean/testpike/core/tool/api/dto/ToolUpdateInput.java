package com.sixbean.testpike.core.tool.api.dto;


public record ToolUpdateInput(
        int expectedVersion,
        String name,
        String category,
        String description,
        String body,
        String tagsJson,
        String inputSchemaJson,
        String outputSchemaJson,
        Integer execKind,
        String execSpecJson,
        Integer timeoutMs,
        String keywordsJson) {

    /**
     * Shape used before retrieval keywords: kept so every pre-existing
     * construction site stays valid without churn.
     */
    public ToolUpdateInput(int expectedVersion, String name, String category, String description,
                           String body, String tagsJson, String inputSchemaJson,
                           String outputSchemaJson, Integer execKind, String execSpecJson,
                           Integer timeoutMs) {
        this(expectedVersion, name, category, description, body, tagsJson, inputSchemaJson,
                outputSchemaJson, execKind, execSpecJson, timeoutMs, null);
    }
}
