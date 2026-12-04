package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineWatchView;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigBrief;
import com.sixbean.testpike.core.llmconfig.domain.service.LlmConfigService;
import com.sixbean.testpike.core.prompt.domain.component.PromptTemplateStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * Replay-input fingerprint + watermark watch for the golden pipeline axis
 *  (piece 3 of the pipeline-wide golden evaluation).
 *
 * <p>Three mechanical inputs define what a pipeline replay measures: the
 * released (FULL) prompt-template rows of the domain, the project's effective
 * model route (consumed through {@link LlmConfigService#resolveProjectBrief}
 * — the single-source route resolution, no second copy) and the platform
 * build stamp (rebuild = pipeline code changed). Their sha-256 is stored on
 * the pipeline verdict row as its snapshot digest when the replay lands; this
 * watch re-derives the live fingerprint and reports whether the newest
 * pipeline verdict still matches it. A mismatch is the trigger condition the
 * auto-replay dispatch reads — replay is demanded by evidence of change,
 * never by a human having to remember to ask (default posture: automatic).</p>
 *
 * <p>Read-only by design: the watch never burns a model token and never
 * writes the ledger; recording stays on {@link GoldenDriftGate}.</p>
 */
@Component
public class GoldenPipelineChangeWatch {

    private static final Logger log = LoggerFactory.getLogger(GoldenPipelineChangeWatch.class);

    private final JdbcTemplate jdbc;
    private final LlmConfigService llmConfigService;
    private final ObjectProvider<BuildProperties> buildProperties;

    public GoldenPipelineChangeWatch(JdbcTemplate jdbc, LlmConfigService llmConfigService,
                                     ObjectProvider<BuildProperties> buildProperties) {
        this.jdbc = jdbc;
        this.llmConfigService = llmConfigService;
        this.buildProperties = buildProperties;
    }

    /**
     * sha-256 hex over the live replay inputs of one pipeline: released
     * template rows (name:id:version, ordered), the effective route brief
     * (name:id) and the build stamp. Deterministic for identical inputs;
     * missing pieces read as fixed sentinels so an absent route still hashes.
     */
    public String fingerprint(String domain, long projectId) {
        StringBuilder material = new StringBuilder("templates=");
        List<String> rows = jdbc.queryForList(
                "SELECT name || ':' || id || ':' || version FROM tp_prompt_template"
                        + " WHERE domain = ? AND status = ? ORDER BY name, id",
                String.class, requireText(domain, "pipeline domain"), PromptTemplateStatus.FULL);
        material.append(String.join("|", rows)).append(";route=");
        String route = "none";
        try {
            LlmConfigBrief brief = llmConfigService.resolveProjectBrief(projectId);
            if (brief != null) {
                route = brief.name() + ":" + brief.id();
            }
        } catch (Exception routeFailure) {
            // A route read that fails must not fake "no change": it folds
            // into the sentinel and the dispatch side decides.
            log.warn("golden pipeline watch could not resolve the route of project {} ({})",
                    projectId, routeFailure.getMessage());
        }
        material.append(route).append(";build=").append(buildStamp());
        return sha256Hex(material.toString());
    }

    /**
     * Watch view for one pipeline: current fingerprint vs the digest stored on
     * the newest pipeline verdict of (domain, name). No verdict at all still
     * needs a replay — an untested change has no admission evidence.
     */
    public GoldenPipelineWatchView watch(long projectId, String domain, String name) {
        String d = requireText(domain, "pipeline domain");
        String n = requireText(name, "pipeline name");
        String current = fingerprint(d, projectId);
        String watermark = latestPipelineDigest(d, n);
        return new GoldenPipelineWatchView(d, n, current, watermark, !current.equals(watermark));
    }

    /** Digest of the newest pipeline-axis verdict for (domain, name), null when none. */
    private String latestPipelineDigest(String domain, String name) {
        List<String> digests = jdbc.queryForList(
                "SELECT snapshot_digest FROM tp_ai_golden_drift_verdict"
                        + " WHERE comparison_kind = 'pipeline' AND template_domain = ? AND template_name = ?"
                        + " ORDER BY id DESC LIMIT 1",
                String.class, domain, name);
        return digests.isEmpty() ? null : digests.get(0);
    }

    /** Build stamp of the running platform; "absent" when no build-info was packaged. */
    private String buildStamp() {
        BuildProperties props = buildProperties.getIfAvailable();
        if (props == null) {
            return "absent";
        }
        return props.getVersion() + "@" + props.getTime();
    }

    private static String sha256Hex(String material) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the JDK specification", impossible);
        }
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " must not be blank for a pipeline watch");
        }
        return value.trim();
    }
}
