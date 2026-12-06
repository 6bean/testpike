package com.sixbean.testpike.core.aichat.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.core.aichat.domain.service.impl.CaseWriteDraftStrategy;
import com.sixbean.testpike.core.cases.domain.component.PlainReferenceAssemblyResult;
import com.sixbean.testpike.core.cases.domain.component.PlainReferenceAutoAssembler;
import com.sixbean.testpike.core.cases.domain.component.ProjectReferenceKeyCatalog;
import com.sixbean.testpike.core.cases.domain.component.ReferenceAssemblyCandidate;
import com.sixbean.testpike.core.cases.domain.component.ReferenceAssemblyHit;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.config.domain.component.IntegerConfigReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Consumer wiring of plain-language reference auto-assembly onto case-write
 * drafts (reference auto-assembly batch): the mint point decorates, the landing point honours
 * revocations.
 *
 * <p>How the flow works: when a case-write draft is journaled, every step
 * description is checked against the project key catalog
 * ({@link ProjectReferenceKeyCatalog} feeding {@link PlainReferenceAutoAssembler}).
 * A token naming exactly one catalog key is replaced by its canonical
 * {@code {{NS:key}}} form and the change is recorded on the step as an
 * {@code autoRefs} entry, so the confirm card can offer a per-entry revoke
 * instead of a silent rewrite. An ambiguous token is NEVER decorated: it is
 * listed once under {@code refCandidates} with its proposals, and the human
 * picks one through the existing confirm gate — the write still waits behind
 * the confirm token, nothing auto-applies.
 *
 * <p>Revocation contract read back at landing
 * ({@link CaseWriteDraftStrategy}): an entry flagged {@code revoked} is undone
 * only while the canonical form still occurs exactly once in the stored
 * description; if the text was edited meanwhile the user's text wins and the
 * undo is skipped rather than guessing. Red line kept: a reference that is
 * missing is never silently filled with an empty value, and this component
 * never fabricates keys outside the catalog.
 *
 * <p>Failure posture: a catalog read error (e.g. a malformed environment
 * configuration of that project) leaves the payload byte-identical and logs —
 * losing the card would be worse than presenting it undecorated, and the save
 * gate still refuses any truly invalid reference later.
 */
@Component
public class DraftReferenceAssembly {

    private static final Logger log = LoggerFactory.getLogger(DraftReferenceAssembly.class);

    /** Hot-updatable noise floor for token decoration (system configuration key). */
    static final String MIN_TOKEN_LENGTH_KEY = "reference.assembly.min-token-length";
    static final int MIN_TOKEN_LENGTH_FALLBACK = 3;

    private final ProjectReferenceKeyCatalog keyCatalog;
    private final PlainReferenceAutoAssembler assembler;
    private final ConfigCacheHolder configCacheHolder;
    private final ObjectMapper objectMapper;

    public DraftReferenceAssembly(ProjectReferenceKeyCatalog keyCatalog,
                                  PlainReferenceAutoAssembler assembler,
                                  ConfigCacheHolder configCacheHolder,
                                  ObjectMapper objectMapper) {
        this.keyCatalog = keyCatalog;
        this.assembler = assembler;
        this.configCacheHolder = configCacheHolder;
        this.objectMapper = objectMapper;
    }

    /**
     * Mint-point entry: resolve the project catalog and the configured noise
     * floor, then decorate the case-write payload step descriptions.
     *
     * @param payloadJson proposal body as emitted by the model
     * @param projectId   owning project of the draft origin
     * @return decorated payload text, or the input unchanged when nothing hit
     *         or the catalog could not be read
     */
    public String weaveCaseDraftPayload(String payloadJson, long projectId) {
        Map<String, List<String>> catalog;
        try {
            catalog = keyCatalog.keysByFamily(projectId);
        } catch (RuntimeException e) {
            log.warn("reference auto-assembly skipped for project {}: {}", projectId, e.getMessage());
            return payloadJson;
        }
        return decorateStepsText(payloadJson, catalog, currentMinTokenLength());
    }

    /**
     * Pure decoration pass over the steps array (single-testable seam). A
     * payload without an object shape or without steps passes through
     * untouched; re-serialization happens only when something actually hit.
     */
    String decorateStepsText(String payloadJson, Map<String, List<String>> catalog, int minTokenLength) {
        JsonNode root;
        try {
            root = objectMapper.readTree(payloadJson);
        } catch (Exception e) {
            return payloadJson;
        }
        if (!root.isObject()) {
            return payloadJson;
        }
        ObjectNode envelope = (ObjectNode) root;
        JsonNode steps = envelope.get("steps");
        if (steps == null || !steps.isArray()) {
            return payloadJson;
        }
        boolean changed = false;
        Set<String> candidateKeys = new LinkedHashSet<>();
        ArrayNode candidates = null;
        for (JsonNode stepNode : steps) {
            if (!stepNode.isObject()) {
                continue;
            }
            String description = stepNode.path("description").asText(null);
            PlainReferenceAssemblyResult result =
                    assembler.assemble(description, catalog, minTokenLength);
            if (!result.changed() && result.candidates().isEmpty()) {
                continue;
            }
            ObjectNode step = (ObjectNode) stepNode;
            if (result.changed()) {
                step.put("description", result.assembledText());
                ArrayNode autoRefs = step.putArray("autoRefs");
                for (ReferenceAssemblyHit hit : result.hits()) {
                    ObjectNode entry = autoRefs.addObject();
                    entry.put("id", hit.id());
                    entry.put("family", hit.family());
                    entry.put("key", hit.canonicalKey());
                    entry.put("token", hit.rawToken());
                    entry.put("canonical", hit.canonical());
                    entry.put("revoked", false);
                }
                changed = true;
            }
            for (ReferenceAssemblyCandidate candidate : result.candidates()) {
                if (candidateKeys.add(candidate.rawToken().toLowerCase())) {
                    if (candidates == null) {
                        candidates = envelope.putArray("refCandidates");
                    }
                    ObjectNode entry = candidates.addObject();
                    entry.put("token", candidate.rawToken());
                    ArrayNode proposals = entry.putArray("proposals");
                    candidate.proposalForms().forEach(proposals::add);
                    changed = true;
                }
            }
        }
        if (!changed) {
            return payloadJson;
        }
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            log.warn("reference auto-assembly re-serialization failed, card kept as emitted: {}", e.getMessage());
            return payloadJson;
        }
    }

    /**
     * Landing-point read of one step: undo every auto-added reference the
     * human revoked on the card, keep the ones left active. Conservative on
     * edited text — an undo is applied only while the canonical form still
     * occurs exactly once, so a revoke never mangles an author-typed span.
     */
    public static String applyRevocations(String description, JsonNode autoRefs) {
        if (description == null || description.isEmpty()
                || autoRefs == null || !autoRefs.isArray()) {
            return description;
        }
        String current = description;
        for (JsonNode entry : autoRefs) {
            if (!entry.path("revoked").asBoolean(false)) {
                continue;
            }
            String canonical = entry.path("canonical").asText("");
            String token = entry.path("token").asText("");
            if (canonical.isEmpty() || token.isEmpty()
                    || countOccurrences(current, canonical) != 1) {
                continue;
            }
            current = current.replace(canonical, token);
        }
        return current;
    }

    /** Noise floor for decoration, hot-updatable through the config cache. */
    int currentMinTokenLength() {
        return IntegerConfigReader.read(configCacheHolder, log,
                MIN_TOKEN_LENGTH_KEY, MIN_TOKEN_LENGTH_FALLBACK);
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
