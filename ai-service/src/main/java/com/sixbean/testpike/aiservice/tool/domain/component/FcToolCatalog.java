package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolFunction;
import com.sixbean.testpike.aiservice.llm.domain.component.SysConfigInts;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * AP-5 deferred tool-catalog assembly ; adjudication
 * count the FC prompt keeps a small core set resident plus this file's built-in
 * {@code search_tools} meta def, while every other assembled candidate rides a
 * compact system-prompt catalog line and is materialized on demand (Hermes
 * posture: search → describe → call).
 * <p>Two invariants the split must never break: the routing index (dispatcher
 * authorization surface) keeps EVERY assembled candidate — deferral shrinks
 * the prompt, never the five-way intersection verdict computed upstream by
 * core; and a project with no executable candidate still yields the legacy
 * empty plan untouched (plain-completion semantics byte-identical).
 * <p>K8 hot keys, read fresh on every decision (FcRoundPolicy posture — no
 * caching, change takes effect next assembly):
 * {@code ai.tool.catalog-threshold} (default 20; ≤0 disables the count tier —
 * trigger gate written per the adjudication's honest-account note that below
 * ~20 tools deferral costs more than it buys), {@code ai.tool.catalog-window-ratio}
 * (percent of the routed context window the candidate definitions may occupy,
 * default 3 within the 1-5 band; 0 turns the ratio tier off) and
 * {@code ai.tool.catalog-core-tools}
 * (comma-separated names staying resident; default empty = dialog built-ins
 * only) and {@code ai.tool.catalog-expand-max} (default 8 tools materialized
 * per search).
 */
@Component
public class FcToolCatalog {

    /** FC name of the meta-tool (adjudication word: search_tools). */
    public static final String NAME = "search_tools";

    /** K8 key: executable count above which non-core tools go to the catalog. */
    public static final String KEY_THRESHOLD = "ai.tool.catalog-threshold";
    /** K8 key: comma-separated tool names that always stay resident. */
    public static final String KEY_CORE_TOOLS = "ai.tool.catalog-core-tools";
    /** K8 key: max tools materialized per search_tools call. */
    public static final String KEY_EXPAND_MAX = "ai.tool.catalog-expand-max";
    /** K8 key: default answer detail tier when the call omits {@code detail}. */
    public static final String KEY_DEFAULT_DETAIL = "ai.tool.catalog-default-detail";
    /** K8 key: percent of the routed context window the candidate defs may occupy. */
    public static final String KEY_WINDOW_RATIO = "ai.tool.catalog-window-ratio";

    /** Detail tier: names only, no definition mounted. */
    public static final String DETAIL_NAME = "name";
    /** Detail tier: names plus the tool description, no definition mounted. */
    public static final String DETAIL_DESC = "desc";
    /** Detail tier: full input schema mounted (shipped default, legacy shape). */
    public static final String DETAIL_SCHEMA = "schema";

    static final String DEFAULT_DETAIL = DETAIL_SCHEMA;

    /**
     * Weight of a fully similar tool under the semantic index: below a literal
     * name match (100) and above a registered keyword match (30), so the literal
     * signals keep their order while a semantic-only hit still surfaces.
     */
    static final int SEMANTIC_WEIGHT = 80;


    static final int DEFAULT_THRESHOLD = 20;
    static final int DEFAULT_EXPAND_MAX = 8;
    /** Ratio tier defaults: 3% of the window, accepted band 1-5% (MCP guidance). */
    static final int DEFAULT_WINDOW_RATIO_PERCENT = 3;
    static final int MIN_WINDOW_RATIO_PERCENT = 1;
    static final int MAX_WINDOW_RATIO_PERCENT = 5;

    private static final String SEARCH_PARAMETERS_JSON = """
            {"type":"object","properties":{
              "query":{"type":"string",
                "description":"工具名片段或能力关键词（子串匹配工具目录条目，英文名片段命中率最高；查项目数据本身可走 apiAccess.catalog）"}}},"required":["query"]}""";

    private static final String SEARCH_DESCRIPTION =
            "检索完整工具目录，返回匹配工具的完整参数结构；"
                    + "当前会话没有的能力先调用本工具检索，再按返回的参数调用对应工具。";

    private final CoreGateway coreGateway;
    private final ObjectMapper mapper;
    private final ToolCatalogSemanticIndex semanticIndex;

    /** Container wiring: the catalog ranks literals plus the semantic index. */
    @org.springframework.beans.factory.annotation.Autowired
    public FcToolCatalog(CoreGateway coreGateway, ObjectMapper mapper,
                         ToolCatalogSemanticIndex semanticIndex) {
        this.coreGateway = coreGateway;
        this.mapper = mapper;
        this.semanticIndex = semanticIndex;
    }

    /** Literal-only shape (no semantic ranking) for callers that build the catalog by hand. */
    public FcToolCatalog(CoreGateway coreGateway, ObjectMapper mapper) {
        this(coreGateway, mapper, null);
    }

    /** Routing predicate for the ReAct loop (built-in, never dispatcher-routed). */
    public static boolean isSearchCall(String toolName) {
        return NAME.equals(toolName);
    }

    /** Current threshold (>0 enables the count tier). */
    public int threshold() {
        return SysConfigInts.parseInt(coreGateway.getSysConfig(KEY_THRESHOLD), DEFAULT_THRESHOLD);
    }

    /**
     * Prompt share the candidate definitions may occupy, in percent of the
     * routed context window. 0 = the ratio tier is off; out-of-band or
     * unparseable values fall back to the shipped 3% rather than steering the
     * gate (one hand-typed value never rewrites behavior silently).
     */
    public int windowRatioPercent() {
        int raw = SysConfigInts.parseInt(coreGateway.getSysConfig(KEY_WINDOW_RATIO), -1);
        if (raw == 0) {
            return 0;
        }
        return raw >= MIN_WINDOW_RATIO_PERCENT && raw <= MAX_WINDOW_RATIO_PERCENT
                ? raw : DEFAULT_WINDOW_RATIO_PERCENT;
    }

    /** Names that stay resident even when the catalog is active. */
    public Set<String> coreToolNames() {
        String raw = coreGateway.getSysConfig(KEY_CORE_TOOLS);
        Set<String> names = new LinkedHashSet<>();
        if (raw != null) {
            for (String part : raw.split(",")) {
                String name = part.trim();
                if (!name.isEmpty()) {
                    names.add(name);
                }
            }
        }
        return Set.copyOf(names);
    }

    /** Trigger gate (count tier only; the assembly path calls {@link #decide}). */
    public boolean active(int executableCount) {
        return decide(executableCount, 0, null).active();
    }

    /**
     * Trigger decision across both tiers. The count tier keeps its shipped
     * shape (threshold > 0 and more executable tools than it); the ratio tier
     * compares the measured definition cost against the routed context window
     * (never an estimate — the caller measures the assembled plan). The two
     * tiers open the same door, so whichever is reached first decides: the
     * gate is active as soon as either holds. With no window in hand (route
     * unavailable, or ratio tier configured off) the count tier alone governs,
     * byte-identical to the pre-ratio behavior.
     */
    public CatalogGate decide(int executableCount, int definitionTokens, Integer contextWindowTokens) {
        int threshold = threshold();
        int ratioPercent = windowRatioPercent();
        boolean countTier = threshold > 0 && executableCount > threshold;
        boolean ratioTier = ratioPercent > 0 && contextWindowTokens != null
                && contextWindowTokens > 0
                && definitionTokens > (long) contextWindowTokens * ratioPercent / 100;
        return new CatalogGate(countTier || ratioTier, countTier, ratioTier, executableCount,
                definitionTokens, contextWindowTokens, ratioPercent, threshold);
    }

    /** One gate verdict, kept whole so the live account can name the tier that fired. */
    public record CatalogGate(boolean active, boolean countTier, boolean ratioTier,
                              int executableCount, int definitionTokens,
                              Integer contextWindowTokens, int ratioPercent, int threshold) {
    }

    /** Definition mounted whenever the catalog is active. */
    public ChatToolDef searchToolDef() {
        return new ChatToolDef(new ChatToolFunction(NAME, SEARCH_DESCRIPTION, readStaticParameters()));
    }

    /** One schema-ready def per candidate (null = fail-closed drop, shared reader). */
    public ChatToolDef toolDefOf(ToolFcAssemblyRemoteItem item) {
        JsonNode parameters = FcSchemaReader.read(mapper, item);
        return parameters == null ? null
                : new ChatToolDef(new ChatToolFunction(item.name(), null, parameters));
    }

    /**
     * Compact catalog index for the system prompt: one line per deferred tool
     * (name — schema top-level description when present), plus the pointer to
     * the meta-tool. Bounded by the deferred set itself, never the full tool
     * table — this is the whole point of deferral.
     */
    public String catalogNote(List<ToolFcAssemblyRemoteItem> deferred) {
        StringBuilder note = new StringBuilder("\n\n工具目录（以下工具需先检索后使用，用 ")
                .append(NAME).append(" 按关键词检索完整参数后再调用）：");
        for (ToolFcAssemblyRemoteItem item : deferred) {
            String desc = descriptionOf(item);
            note.append("\n- ").append(item.name());
            if (!desc.isEmpty()) {
                note.append(" — ").append(desc);
            }
        }
        return note.toString();
    }

    /**
     * Execute one search: case-insensitive substring match over tool names and
     * schema descriptions, capped at the expand key; matched tools come back
     * both as model-visible text (name + full schema) and as ready-to-mount
     * definitions for the loop. A blank query refuses readably; an unmatched
     * keyword is answered honestly (the search ran, its ledger is empty — no
     * expansion). Neither path ever throws (fail-soft posture shared with the
     * dispatcher).
     */
    public FcCatalogSearchOutcome execute(String argumentsJson,
                                          List<ToolFcAssemblyRemoteItem> deferred) {
        String query = readArgument(argumentsJson, "query");
        if (query == null) {
            return refused("search_tools 缺少 query 参数：请传入工具名或能力关键词。");
        }
        String needle = query.toLowerCase(Locale.ROOT);
        List<String> tokens = tokensOf(needle);
        String detail = resolveDetail(argumentsJson);
        int cap = SysConfigInts.positiveInt(coreGateway.getSysConfig(KEY_EXPAND_MAX), DEFAULT_EXPAND_MAX);
        List<RankedHit> hits = new ArrayList<>();
        Map<String, Double> semantic = semanticIndex == null
                ? Map.of()
                : semanticIndex.similarityScores(query, deferred);
        for (ToolFcAssemblyRemoteItem item : deferred) {
            int score = scoreOf(item, needle, tokens);
            Double similarity = semantic.get(item.name());
            if (similarity != null) {
                score += (int) Math.round(similarity * SEMANTIC_WEIGHT);
            }
            if (score > 0) {
                hits.add(new RankedHit(item, score));
            }
        }
        if (hits.isEmpty()) {
            // The search itself executed — an empty answer is not a failure.
            // Reporting it as a refusal rendered every catalog miss as
            // "tool not executed (rejected or failed)" on the dialog trace,
            // which users (correctly) read as a malfunction. Honest shape:
            // success with the empty ledger + next-step guidance, including
            // the generic interface door for platform data itself.
            return new FcCatalogSearchOutcome("工具目录中没有匹配「" + query
                    + "」的工具：换关键词重试（工具名片段或英文能力词优先），"
                    + "或走 apiAccess.catalog 检索本项目接口目录后用 apiAccess.read 代读数据。",
                    true, List.of());
        }
        hits.sort(Comparator.comparingInt(RankedHit::score).reversed()
                .thenComparing(hit -> hit.item().name()));
        StringBuilder content = new StringBuilder();
        List<ChatToolDef> expanded = new ArrayList<>();
        for (int i = 0; i < hits.size() && i < cap; i++) {
            ToolFcAssemblyRemoteItem item = hits.get(i).item();
            if (content.length() > 0) {
                content.append('\n');
            }
            if (DETAIL_NAME.equals(detail)) {
                content.append(item.name());
                continue;
            }
            if (DETAIL_DESC.equals(detail)) {
                content.append(item.name());
                String summary = Objects.requireNonNullElse(item.description(), "").trim();
                if (summary.isEmpty()) {
                    summary = descriptionOf(item);
                }
                if (!summary.isEmpty()) {
                    content.append(" — ").append(summary);
                }
                continue;
            }
            ChatToolDef def = toolDefOf(item);
            if (def == null) {
                continue;   // fail-closed (already journaled by the shared reader)
            }
            content.append(item.name()).append(" | ").append(item.inputSchemaJson());
            expanded.add(def);
        }
        return new FcCatalogSearchOutcome(content.toString(), true, List.copyOf(expanded));
    }

    /** One scored catalog hit; the score only orders the answer, never gates it. */
    private record RankedHit(ToolFcAssemblyRemoteItem item, int score) {
    }

    private FcCatalogSearchOutcome refused(String reason) {
        return new FcCatalogSearchOutcome(reason, false, List.of());
    }

    /**
     * Match score across the four searchable surfaces — name, owner-registered
     * keywords, the tool description and the input-schema description. Zero
     * means "not a hit"; anything above zero is a hit whose rank follows the
     * score (name matches first, then keywords, then prose).
     */
    private int scoreOf(ToolFcAssemblyRemoteItem item, String needle, List<String> tokens) {
        String name = lower(item.name());
        String toolDesc = lower(item.description());
        String schemaDesc = lower(descriptionOf(item));
        List<String> keywords = keywordsOf(item);
        int score = 0;
        if (name.contains(needle)) {
            score += 100;
        }
        if (toolDesc.contains(needle)) {
            score += 20;
        }
        if (schemaDesc.contains(needle)) {
            score += 10;
        }
        for (String keyword : keywords) {
            if (keyword.contains(needle) || needle.contains(keyword)) {
                score += 30;
            }
        }
        for (String token : tokens) {
            if (token.equals(needle)) {
                continue;   // already scored by the whole-query pass above
            }
            if (name.contains(token)) {
                score += 40;
            }
            if (toolDesc.contains(token)) {
                score += 15;
            }
            if (schemaDesc.contains(token)) {
                score += 8;
            }
            for (String keyword : keywords) {
                if (keyword.contains(token) || token.contains(keyword)) {
                    score += 25;
                    break;
                }
            }
        }
        return score;
    }

    /** Query split into word tokens (blank and single-character fragments dropped). */
    private List<String> tokensOf(String needle) {
        List<String> tokens = new ArrayList<>();
        for (String part : needle.split("[\\s,;\\uFF0C\\u3001\\uFF1B]+")) {
            String token = part.trim();
            if (token.length() >= 2 && !tokens.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    /** Registered keywords, lower-cased; malformed payloads degrade to none. */
    private List<String> keywordsOf(ToolFcAssemblyRemoteItem item) {
        String raw = item.keywordsJson();
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            JsonNode node = mapper.readTree(raw);
            if (!node.isArray()) {
                return List.of();
            }
            List<String> keywords = new ArrayList<>();
            for (JsonNode entry : node) {
                String text = entry.asText("").trim().toLowerCase(Locale.ROOT);
                if (!text.isEmpty()) {
                    keywords.add(text);
                }
            }
            return keywords;
        } catch (Exception e) {
            return List.of();
        }
    }

    /**
     * Answer tier: the call's own {@code detail} wins, else the configured
     * default, else the shipped schema tier (keeps every pre-existing caller
     * byte-identical). Unknown values never throw — they degrade to the default.
     */
    private String resolveDetail(String argumentsJson) {
        String explicit = readArgument(argumentsJson, "detail");
        if (explicit != null) {
            String lowered = explicit.toLowerCase(Locale.ROOT);
            if (DETAIL_NAME.equals(lowered) || DETAIL_DESC.equals(lowered) || DETAIL_SCHEMA.equals(lowered)) {
                return lowered;
            }
        }
        String configured = coreGateway.getSysConfig(KEY_DEFAULT_DETAIL);
        if (configured != null) {
            String lowered = configured.trim().toLowerCase(Locale.ROOT);
            if (DETAIL_NAME.equals(lowered) || DETAIL_DESC.equals(lowered) || DETAIL_SCHEMA.equals(lowered)) {
                return lowered;
            }
        }
        return DEFAULT_DETAIL;
    }

    private String readArgument(String argumentsJson, String field) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return null;
        }
        try {
            String value = mapper.readTree(argumentsJson).path(field).asText(null);
            return value == null || value.isBlank() ? null : value.trim();
        } catch (Exception e) {
            return null;
        }
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    /** Schema top-level description (empty when absent/unparseable). */
    private String descriptionOf(ToolFcAssemblyRemoteItem item) {
        JsonNode node = FcSchemaReader.read(mapper, item);
        return node == null ? "" : Objects.requireNonNullElse(node.path("description").asText(""), "");
    }

    private JsonNode readStaticParameters() {
        try {
            ObjectNode root = (ObjectNode) mapper.readTree(SEARCH_PARAMETERS_JSON);
            ObjectNode detail = ((ObjectNode) root.path("properties")).putObject("detail");
            detail.put("type", "string");
            detail.putArray("enum").add(DETAIL_NAME).add(DETAIL_DESC).add(DETAIL_SCHEMA);
            detail.put("description", "How much each hit returns: name, desc, or schema"
                    + " (default schema). Use name or desc when only the tool list is needed.");
            return root;
        } catch (Exception e) {
            throw new IllegalStateException("search_tools static schema must parse", e);
        }
    }
}
