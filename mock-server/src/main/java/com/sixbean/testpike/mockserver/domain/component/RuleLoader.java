package com.sixbean.testpike.mockserver.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pull-based rule loader: polls the core version-pinned snapshots and holds one
 * pin per space. The traffic plane routes {@code /mocks/{spaceKey}/...} to the
 * pin of that handle, so every published space is served by the same instance.
 * <p>Two modes exist for compatibility: an explicitly configured
 * {@code testpike.mock.load.space-key} keeps the historical single-space mode
 * (only that handle is polled), while an empty value polls the core's published
 * space list and refreshes each handle. A content drift swaps the whole pin;
 * an unreachable core keeps the last good pin and reports staleness.
 */
@Component
public class RuleLoader {

    /** Tolerant reader for the snapshot envelope (unknown future fields ignored). */
    private static final ObjectMapper SNAPSHOT_MAPPER = new ObjectMapper();

    private final RestClient coreClient;
    private final String configuredSpaceKey;
    private final long stalenessWarnSeconds;
    /** Serving pins by routing handle; a retired space's pin is dropped on the next round. */
    private final Map<String, SpacePin> pins = new ConcurrentHashMap<>();
    /** Machine parser rides the shared declaration kernel (constructed like the index). */
    private final MockScenarioMachines scenarioMachines =
            new MockScenarioMachines(new com.sixbean.testpike.common.mock.MockScenarioRules());

    /** Aggregate diagnostics for the load-state page (multi-space mode). */
    private volatile LocalDateTime lastSuccessAt;
    private volatile int consecutiveFailures;
    private volatile String lastError;
    /** Most recently confirmed pin — the primary view when no handle is configured. */
    private volatile SpacePin lastServedPin;

    public RuleLoader(RestClient coreClient,
                      @Value("${testpike.mock.load.space-key:}") String spaceKey,
                      @Value("${testpike.mock.load.staleness-warn-seconds:30}") long stalenessWarnSeconds) {
        this.coreClient = coreClient;
        this.configuredSpaceKey = spaceKey == null ? "" : spaceKey.trim();
        this.stalenessWarnSeconds = stalenessWarnSeconds;
    }

    /** Background poll tick; cadence comes from configuration, never hardcoded. */
    @Scheduled(fixedDelayString = "${testpike.mock.load.interval-milliseconds:3000}")
    public void poll() {
        refresh();
    }

    /** Refresh every served handle (single configured handle, or all published spaces). */
    public void refresh() {
        if (!configuredSpaceKey.isEmpty()) {
            refreshSpace(configuredSpaceKey);
            return;
        }
        List<String> handles;
        try {
            handles = fetchPublishedHandles();
        } catch (Exception ex) {
            recordRoundFailure(ex.getClass().getSimpleName() + ": " + ex.getMessage());
            return;
        }
        List<String> failures = new ArrayList<>();
        for (String handle : handles) {
            String failure = refreshSpace(handle);
            if (failure != null) {
                failures.add(handle + "=" + failure);
            }
        }
        // A space that is no longer published stops serving at once: its pin is
        // dropped, so the traffic plane answers fail-closed for that handle.
        pins.keySet().retainAll(new LinkedHashSet<>(handles));
        consecutiveFailures = failures.size();
        lastError = failures.isEmpty() ? null : String.join("; ", failures);
    }

    private List<String> fetchPublishedHandles() {
        String json = coreClient.get()
                .uri(uri -> uri.path("/internal/mock/snapshot/list").build())
                .retrieve()
                .body(String.class);
        JsonNode root;
        try {
            root = SNAPSHOT_MAPPER.readTree(json == null ? "{}" : json);
        } catch (Exception ex) {
            throw new IllegalStateException("published-space list is not valid JSON: " + ex.getMessage());
        }
        if (!"0".equals(root.path("code").asText(""))) {
            throw new IllegalStateException("core rejected the published-space list (code="
                    + root.path("code").asText("?") + ")");
        }
        List<String> handles = new ArrayList<>();
        for (JsonNode row : root.path("data")) {
            String handle = row.isTextual() ? row.asText() : row.path("spaceKey").asText("");
            if (!handle.isBlank()) {
                handles.add(handle.trim());
            }
        }
        return handles;
    }

    /** Fetch one handle's snapshot and re-pin it on content drift. */
    private String refreshSpace(String handle) {
        try {
            String json = coreClient.get()
                    .uri(uri -> uri.path("/internal/mock/snapshot")
                            .queryParam("spaceKey", handle).build())
                    .retrieve()
                    .body(String.class);
            JsonNode root = SNAPSHOT_MAPPER.readTree(json == null ? "{}" : json);
            if (!"0".equals(root.path("code").asText(""))) {
                return failSpace(handle, "core rejected the snapshot fetch (code="
                        + root.path("code").asText("?") + ")");
            }
            JsonNode data = root.path("data");
            String version = data.path("version").asText(null);
            if (version == null || version.isBlank()) {
                return failSpace(handle, "snapshot arrived without a content version");
            }
            SpacePin held = pins.get(handle);
            if (held != null && version.equals(held.version())) {
                // no content drift: the held index is already the served truth
                held.markHealthy();
                this.lastServedPin = held;
                this.lastSuccessAt = LocalDateTime.now();
                this.lastError = null;
                return null;
            }
            // Parse before publishing: an unparsable row must not tear down the
            // index that live traffic is currently served from. Machines and
            // stubs swap as one unit — a rule set stepped against the previous
            // machine map would advance lanes onto undeclared states.
            List<MockLoadedStub> loaded = MockRuleIndex.parseStubs(data.path("stubs"));
            Map<String, MockScenarioMachine> machines = scenarioMachines.parse(data.path("scenarios"));
            MockRuleIndex index = new MockRuleIndex();
            index.replaceAll(loaded, machines);
            JsonNode space = data.path("space");
            SpacePin next = new SpacePin(handle, version,
                    longOrNull(space.path("id")),
                    longOrNull(space.path("projectId")),
                    // The open box rides the same pin swap; absent/null = open state.
                    longOrNull(data.path("activeRecordingId")),
                    textOrNull(space.path("proxyTargetUrl")),
                    // Tolerant read: absent/unknown ladder decodes to the derived
                    // default, never a silent rung switch-off.
                    missPolicyOrNull(space.path("missPolicy")),
                    chaosOf(space.path("chaosPercent")),
                    index, LocalDateTime.now());
            pins.put(handle, next);
            this.lastServedPin = next;
            this.lastSuccessAt = LocalDateTime.now();
            this.lastError = null;
            return null;
        } catch (Exception ex) {
            return failSpace(handle, ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }

    private String failSpace(String handle, String reason) {
        SpacePin held = pins.get(handle);
        if (held != null) {
            held.markFailure(reason);
        }
        return reason;
    }

    private void recordRoundFailure(String reason) {
        this.consecutiveFailures++;
        this.lastError = reason;
    }

    private static Long longOrNull(JsonNode node) {
        return (node.isMissingNode() || node.isNull()) ? null : node.asLong();
    }

    private static String textOrNull(JsonNode node) {
        return (node.isMissingNode() || node.isNull()) ? null : node.asText();
    }

    private static String missPolicyOrNull(JsonNode node) {
        if (node.isMissingNode() || node.isNull()
                || !com.sixbean.testpike.common.mock.MockMissPolicies.isKnown(node.asText())) {
            return com.sixbean.testpike.common.mock.MockMissPolicies.DEFAULT_POLICY;
        }
        return node.asText();
    }

    private static int chaosOf(JsonNode node) {
        return (node.isMissingNode() || node.isNull())
                ? 0 : Math.max(0, Math.min(100, node.asInt(0)));
    }

    /** Pin of one routing handle, or null when nothing is pinned for it yet. */
    public SpacePin pin(String spaceKey) {
        String key = spaceKey == null ? "" : spaceKey.trim();
        return key.isEmpty() ? null : pins.get(key);
    }

    /** The pin the diagnostics page reads: the configured handle, else the latest confirmed one. */
    private SpacePin primaryPin() {
        if (!configuredSpaceKey.isEmpty()) {
            return pins.get(configuredSpaceKey);
        }
        return lastServedPin;
    }

    /** The primary rule index (single-space diagnostics; traffic reads {@link #pin(String)}). */
    public MockRuleIndex ruleIndex() {
        SpacePin pin = primaryPin();
        return pin == null ? new MockRuleIndex() : pin.index();
    }

    public boolean everLoaded() {
        return primaryPin() != null;
    }

    public String pinnedVersion() {
        SpacePin pin = primaryPin();
        return pin == null ? null : pin.version();
    }

    public String pinnedSpaceKey() {
        SpacePin pin = primaryPin();
        return pin == null ? null : pin.spaceKey();
    }

    public Long pinnedSpaceId() {
        SpacePin pin = primaryPin();
        return pin == null ? null : pin.spaceId();
    }

    public Long pinnedProjectId() {
        SpacePin pin = primaryPin();
        return pin == null ? null : pin.projectId();
    }

    public Long activeRecordingId() {
        SpacePin pin = primaryPin();
        return pin == null ? null : pin.activeRecordingId();
    }

    public String proxyTargetUrl() {
        SpacePin pin = primaryPin();
        return pin == null ? null : pin.proxyTargetUrl();
    }

    public String missPolicy() {
        SpacePin pin = primaryPin();
        return pin == null
                ? com.sixbean.testpike.common.mock.MockMissPolicies.DEFAULT_POLICY
                : pin.missPolicy();
    }

    public int chaosPercent() {
        SpacePin pin = primaryPin();
        return pin == null ? 0 : pin.chaosPercent();
    }

    public LocalDateTime lastSuccessAt() {
        if (!configuredSpaceKey.isEmpty()) {
            SpacePin pin = primaryPin();
            return pin == null ? null : pin.lastSuccessAt();
        }
        return lastSuccessAt;
    }

    public int consecutiveFailures() {
        if (!configuredSpaceKey.isEmpty()) {
            SpacePin pin = primaryPin();
            return pin == null ? 0 : pin.consecutiveFailures();
        }
        return consecutiveFailures;
    }

    public String lastError() {
        if (!configuredSpaceKey.isEmpty()) {
            SpacePin pin = primaryPin();
            return pin == null ? lastError : pin.lastError();
        }
        return lastError;
    }

    /** Stale = the primary pin is absent, or it could not be confirmed on recent polls. */
    public boolean isStale() {
        SpacePin pin = primaryPin();
        return pin == null || pin.isStale(stalenessWarnSeconds);
    }

    /** Staleness of one handle (a handle with no pin is stale by definition). */
    public boolean isStale(String spaceKey) {
        SpacePin pin = pin(spaceKey);
        return pin == null || pin.isStale(stalenessWarnSeconds);
    }
}
