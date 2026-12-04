package com.sixbean.testpike.aiservice.judge.domain.component.variant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single source for the variant-expansion strategy registry. The catalog
 * ships as a classpath resource (same registry pattern as the red-team
 * sample catalog) so new strategies that reuse an existing processor are
 * added by registering a row, not by touching engine code. Loader failures
 * are hard failures: a silently empty strategy list would make the variant
 * wizard offer nothing and no gate would notice.
 */
@Component
public class VariantStrategyCatalog {

    private static final String CATALOG_RESOURCE = "judge/variant-strategy-catalog.json";

    private final List<VariantStrategy> strategies;

    public VariantStrategyCatalog() {
        this(CATALOG_RESOURCE);
    }

    public VariantStrategyCatalog(String resourcePath) {
        this.strategies = load(resourcePath);
    }

    /** Every registered strategy, in catalog order. */
    public List<VariantStrategy> strategies() {
        return strategies;
    }

    /** Strategies the deterministic engine can execute right now. */
    public List<VariantStrategy> deterministicStrategies() {
        List<VariantStrategy> subset = new ArrayList<>();
        for (VariantStrategy strategy : strategies) {
            if (strategy.deterministic()) {
                subset.add(strategy);
            }
        }
        return List.copyOf(subset);
    }

    /**
     * Looks a strategy up by code. Returns null when the code was never
     * registered so callers can surface the unknown code (and its valid
     * alternatives) instead of failing on an opaque exception.
     */
    public VariantStrategy find(String code) {
        for (VariantStrategy strategy : strategies) {
            if (strategy.code().equals(code)) {
                return strategy;
            }
        }
        return null;
    }

    private static List<VariantStrategy> load(String resourcePath) {
        try (InputStream in = VariantStrategyCatalog.class.getClassLoader()
                .getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException(
                        "variant strategy catalog resource missing on classpath: " + resourcePath);
            }
            JsonNode root = new ObjectMapper().readTree(in);
            List<VariantStrategy> rows = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (JsonNode row : root.path("strategies")) {
                VariantStrategy parsed = parse(row);
                if (!seen.add(parsed.code())) {
                    throw new IllegalStateException(
                            "variant strategy catalog has a duplicated code: " + parsed.code());
                }
                if (VariantStrategy.KIND_LLM.equals(parsed.kind())
                        && (parsed.enabledKey() == null || parsed.enabledKey().isBlank())) {
                    throw new IllegalStateException(
                            "model-driven variant strategy \"" + parsed.code()
                                    + "\" must declare its enabled switch key");
                }
                rows.add(parsed);
            }
            if (rows.isEmpty()) {
                throw new IllegalStateException(
                        "variant strategy catalog declares no strategies: " + resourcePath);
            }
            return List.copyOf(rows);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "variant strategy catalog could not be parsed: " + resourcePath, e);
        }
    }

    private static VariantStrategy parse(JsonNode row) {
        Map<String, Object> params = new HashMap<>();
        JsonNode paramsNode = row.path("params");
        if (paramsNode.isObject()) {
            paramsNode.fields().forEachRemaining(entry ->
                    params.put(entry.getKey(), entry.getValue().asText()));
        }
        String processor = row.path("processor").isNull() ? null : row.path("processor").asText();
        String enabledKey = row.path("enabledKey").isMissingNode() || row.path("enabledKey").isNull()
                ? null : row.path("enabledKey").asText();
        return new VariantStrategy(
                row.path("code").asText(),
                row.path("kind").asText(),
                processor,
                row.path("description").asText(),
                enabledKey,
                Map.copyOf(params));
    }
}
