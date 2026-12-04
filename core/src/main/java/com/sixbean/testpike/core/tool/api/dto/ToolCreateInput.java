package com.sixbean.testpike.core.tool.api.dto;


public record ToolCreateInput(
        Long projectId,
        String name,
        Integer type,
        String category,
        String description,
        String body,
        String tagsJson,
        String inputSchemaJson,
        String outputSchemaJson,
        Integer execKind,
        String execSpecJson,
        Integer timeoutMs,
        Boolean submitNow,
        String keywordsJson) {

    /**
     * Shape used before retrieval keywords: kept so every pre-existing
     * construction site stays valid without churn.
     */
    public ToolCreateInput(Long projectId, String name, Integer type, String category,
                           String description, String body, String tagsJson,
                           String inputSchemaJson, String outputSchemaJson, Integer execKind,
                           String execSpecJson, Integer timeoutMs, Boolean submitNow) {
        this(projectId, name, type, category, description, body, tagsJson, inputSchemaJson,
                outputSchemaJson, execKind, execSpecJson, timeoutMs, submitNow, null);
    }
}
