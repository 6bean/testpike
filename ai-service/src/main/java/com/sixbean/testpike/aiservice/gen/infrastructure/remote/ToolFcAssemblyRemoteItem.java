package com.sixbean.testpike.aiservice.gen.infrastructure.remote;

/**
 * FC assembly candidate mirror ( U4; GET
 * /internal/tools/project/{pid}/assembly element — contract mirror of core
 * {@code ToolFcAssemblyItem}, JSON field names aligned one-to-one; ai-service
 * must not depend on the core module, hence the local mirror, same as
 * SkillAssemblyRemoteItem).
 *
 * @param functionName registry name from exec_spec-&gt;&gt;'function' (GENKIT/ANALYSIS
 * kinds only; null otherwise) — the analysis dispatch branch
 * routes by this value, never by the user-facing display name
 */
public record ToolFcAssemblyRemoteItem(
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
     * Shape used before the catalog carried argument examples. Kept so
     * every pre-existing construction site stays valid without churn.
     */
    public ToolFcAssemblyRemoteItem(long toolId, String name, int type, Integer execKind,
                                    String inputSchemaJson, int timeoutMs, boolean write,
                                    String functionName, String description, String keywordsJson,
                                    String catalogRevision) {
        this(toolId, name, type, execKind, inputSchemaJson, timeoutMs, write, functionName,
                description, keywordsJson, catalogRevision, null);
    }

    /**
     * Shape used before the catalog stamped a revision on each row. Kept so
     * every pre-existing construction site stays valid without churn.
     */
    public ToolFcAssemblyRemoteItem(long toolId, String name, int type, Integer execKind,
                                    String inputSchemaJson, int timeoutMs, boolean write,
                                    String functionName, String description, String keywordsJson) {
        this(toolId, name, type, execKind, inputSchemaJson, timeoutMs, write, functionName,
                description, keywordsJson, null);
    }

    /**
     * Eight-field shape from before the catalog carried description and
     * keywords. Kept so every pre-existing construction site stays valid.
     */
    public ToolFcAssemblyRemoteItem(long toolId, String name, int type, Integer execKind,
                                    String inputSchemaJson, int timeoutMs, boolean write,
                                    String functionName) {
        this(toolId, name, type, execKind, inputSchemaJson, timeoutMs, write, functionName,
                null, null, null);
    }

    /**
     * Seven-field shape from before the analysis kind (function name absent).
     * Kept so every pre-existing construction site stays valid without churn.
     */
    public ToolFcAssemblyRemoteItem(long toolId, String name, int type, Integer execKind,
                                    String inputSchemaJson, int timeoutMs, boolean write) {
        this(toolId, name, type, execKind, inputSchemaJson, timeoutMs, write, null, null, null,
                null);
    }
}
