package com.sixbean.testpike.core.tags.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Seeds the compliance framework tags from the shipped registry resource.
 * <p>The registry is a JSON resource, not code: adding a framework means adding
 * one entry and restarting, nothing is recompiled. Entries land in the system
 * bucket (project_id = 0) under the compliance namespace so every project reads
 * them without per-project setup, while business pickers read their own
 * namespace and never see them mixed into their own tag lists.
 * <p>Idempotency anchor = the (project_id, namespace, name) uniqueness key:
 * re-running inserts only the missing entries, so a restart or a rolling upgrade
 * never duplicates rows and never touches an entry an operator has edited.
 */
@Component
public class ComplianceFrameworkTagInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ComplianceFrameworkTagInitializer.class);

    /** Registry path inside the classpath; the single source of shipped entries. */
    static final String REGISTRY_RESOURCE = "tags/compliance-framework-tags.json";

    /** System bucket: rows visible to every project without a per-project copy. */
    static final long SYSTEM_BUCKET_PROJECT_ID = 0L;

    /** Namespace 2 = compliance framework tags. */
    static final int NAMESPACE_COMPLIANCE = 2;

    /** Framework entries behave like free tags in the business tag taxonomy. */
    static final int TYPE_FREE_TAG = 4;

    private static final String INSERT_MISSING = """
            INSERT INTO tp_tag_dict (project_id, name, type, namespace)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (project_id, namespace, name) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public ComplianceFrameworkTagInitializer(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> names = loadRegistry();
        int created = 0;
        for (String name : names) {
            created += jdbcTemplate.update(INSERT_MISSING,
                    SYSTEM_BUCKET_PROJECT_ID, name, TYPE_FREE_TAG, NAMESPACE_COMPLIANCE);
        }
        if (created > 0) {
            log.info("Registered {} compliance framework tag(s) in the system bucket", created);
        }
    }

    /**
     * Reads the registry resource. Blank names are skipped and duplicates are
     * collapsed so a hand-edited registry can never break startup on a repeat.
     */
    List<String> loadRegistry() {
        ClassPathResource resource = new ClassPathResource(REGISTRY_RESOURCE);
        try (InputStream in = resource.getInputStream()) {
            JsonNode root = objectMapper.readTree(in);
            JsonNode entries = root.get("entries");
            if (entries == null || !entries.isArray()) {
                throw new IllegalStateException(
                        "compliance framework registry has no entries array: " + REGISTRY_RESOURCE);
            }
            Set<String> names = new LinkedHashSet<>();
            for (JsonNode entry : entries) {
                String name = entry.path("name").asText("").trim();
                if (!name.isEmpty()) {
                    names.add(name);
                }
            }
            return new ArrayList<>(names);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "cannot read compliance framework registry: " + REGISTRY_RESOURCE, e);
        }
    }
}
