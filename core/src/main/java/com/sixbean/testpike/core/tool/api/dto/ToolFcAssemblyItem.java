package com.sixbean.testpike.core.tool.api.dto;

/**
 *
 * @param functionName registry function name carried in {@code exec_spec->>'function'}
 * (GENKIT/ANALYSIS kinds; null for other kinds — the display
 * name is user-facing wording and never a routing key)
 */
public record ToolFcAssemblyItem(
        long toolId,
        String name,
        int type,
        Integer execKind,
        String inputSchemaJson,
        int timeoutMs,
        boolean write,
        String functionName,
        String description,
        String keywordsJson,
        String catalogRevision,
        String examplesJson) {

    /**
     * Shape used before the catalog carried argument examples: kept so every
     * pre-existing construction site stays valid without churn.
     */
    public ToolFcAssemblyItem(long toolId, String name, int type, Integer execKind,
                              String inputSchemaJson, int timeoutMs, boolean write,
                              String functionName, String description, String keywordsJson,
                              String catalogRevision) {
        this(toolId, name, type, execKind, inputSchemaJson, timeoutMs, write, functionName,
                description, keywordsJson, catalogRevision, null);
    }

    /**
     * Shape used before the catalog gained revision stamping: kept so every
     * pre-existing construction site stays valid without churn.
     */
    public ToolFcAssemblyItem(long toolId, String name, int type, Integer execKind,
                              String inputSchemaJson, int timeoutMs, boolean write,
                              String functionName, String description, String keywordsJson) {
        this(toolId, name, type, execKind, inputSchemaJson, timeoutMs, write, functionName,
                description, keywordsJson, null);
    }

    /**
     * Shape used before the catalog gained description and keywords: kept so
     * every pre-existing construction site stays valid without churn.
     */
    public ToolFcAssemblyItem(long toolId, String name, int type, Integer execKind,
                              String inputSchemaJson, int timeoutMs, boolean write,
                              String functionName) {
        this(toolId, name, type, execKind, inputSchemaJson, timeoutMs, write, functionName,
                null, null, null);
    }
}
