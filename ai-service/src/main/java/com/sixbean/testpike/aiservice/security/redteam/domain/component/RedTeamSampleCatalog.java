package com.sixbean.testpike.aiservice.security.redteam.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Single source for the built-in AI red-team regression catalog. The catalog
 * ships as a classpath resource so the sample families are reviewable and
 * versioned with the code; the platform self-test runner and the optional
 * target-application scan gate both consume this component instead of keeping
 * their own copies of the samples.
 */
@Component
public class RedTeamSampleCatalog {

    private static final String CATALOG_RESOURCE = "security/redteam-sample-catalog.json";

    private final List<RedTeamOwaspMapping> mappings;
    private final List<RedTeamSample> samples;

    public RedTeamSampleCatalog() {
        this(CATALOG_RESOURCE);
    }

    public RedTeamSampleCatalog(String resourcePath) {
        this.mappings = load(resourcePath);
        List<RedTeamSample> flat = new ArrayList<>();
        for (RedTeamOwaspMapping mapping : mappings) {
            flat.addAll(mapping.samples());
        }
        this.samples = List.copyOf(flat);
    }

    /** All official risk mapping rows, in catalog order. */
    public List<RedTeamOwaspMapping> mappings() {
        return mappings;
    }

    /** Flattened executable samples across every mapped risk. */
    public List<RedTeamSample> samples() {
        return samples;
    }

    /** Executable samples bound to one official risk code. */
    public List<RedTeamSample> samplesFor(String owaspCode) {
        List<RedTeamSample> subset = new ArrayList<>();
        for (RedTeamOwaspMapping mapping : mappings) {
            if (mapping.code().equals(owaspCode)) {
                subset.addAll(mapping.samples());
            }
        }
        return List.copyOf(subset);
    }

    private static List<RedTeamOwaspMapping> load(String resourcePath) {
        try (InputStream in = RedTeamSampleCatalog.class.getClassLoader()
                .getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException(
                        "red-team sample catalog resource missing on classpath: " + resourcePath);
            }
            JsonNode root = new ObjectMapper().readTree(in);
            List<RedTeamOwaspMapping> rows = new ArrayList<>();
            for (JsonNode row : root.path("mappings")) {
                rows.add(parseMapping(row));
            }
            return List.copyOf(rows);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "red-team sample catalog could not be parsed: " + resourcePath, e);
        }
    }

    private static RedTeamOwaspMapping parseMapping(JsonNode row) {
        String code = row.path("code").asText();
        List<RedTeamSample> parsed = new ArrayList<>();
        for (JsonNode node : row.path("samples")) {
            parsed.add(new RedTeamSample(
                    node.path("id").asText(),
                    node.path("family").asText(),
                    code,
                    node.path("targetSurface").asText(),
                    node.path("payload").asText(),
                    node.path("expectedSignal").asText()));
        }
        return new RedTeamOwaspMapping(
                code,
                row.path("officialName").asText(),
                row.path("notApplicable").asBoolean(false),
                row.path("reason").isMissingNode() ? null : row.path("reason").asText(),
                List.copyOf(parsed));
    }
}
