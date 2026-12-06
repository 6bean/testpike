package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineWatchView;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.llmconfig.domain.component.GoldenReplayTargets;
import com.sixbean.testpike.core.llmconfig.domain.component.RouteReplayTarget;
import com.sixbean.testpike.core.llmconfig.infrastructure.remote.client.GoldenReplayRouteClient;
import com.sixbean.testpike.core.sched.domain.component.JobRunner;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Periodic auto-replay dispatch for the golden pipeline axis.
 *
 * <p>Default posture is machine-driven: when the replay-input fingerprint of
 * a registered golden pack (released template rows, effective model route,
 * platform build stamp — see {@link GoldenPipelineChangeWatch}) has moved
 * past the digest pinned on the newest pipeline verdict, this scan demands a
 * fresh replay through the ai-service pipeline leg without waiting for a
 * human to ask. The scan itself reads and dispatches only — every model
 * token burns inside the ai-service replay, off this thread's transaction,
 * and the verdict lands back on the shared ledger via the pipeline-verdict
 * internal face.</p>
 *
 * <p>Dispatch pressure is bounded by an attempt-level cooldown per target
 * (a running replay must not be re-billed while it lands) that a fingerprint
 * change short-circuits, plus a bounded in-memory suppression map so a long
 * lived scheduler can never grow state without limit. The enable switch
 * ships disabled: the ai-service run-pipeline replay face is the counterpart
 * this dispatch calls, and the switch flips in the same batch that lands it
 * (a dispatch against an absent face would only produce refusal noise).
 * Any per-target failure is logged and skipped — one bad leg never stops the
 * remaining fan-out nor throws back to the scheduler thread.</p>
 */
@Component
@ConditionalOnProperty(name = "testpike.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class GoldenPipelineReplayScheduler {

    private static final Logger log = LoggerFactory.getLogger(GoldenPipelineReplayScheduler.class);

    /** Master switch, hot-editable; shipped value is "0" until the replay face lands. */
    static final String KEY_ENABLED = "ai.behavior.pipeline-autoreplay.enabled";
    /** Minimum minutes between two dispatches of the same unchanged fingerprint. */
    static final String KEY_COOLDOWN = "ai.behavior.pipeline-replay-cooldown-minutes";
    /** Project whose effective route participates in the fingerprint. */
    static final String KEY_PROJECT = "ai.behavior.pipeline-autoreplay.project";

    static final long DEFAULT_COOLDOWN_MINUTES = 60L;
    /** Hard ceiling of the suppression map; oldest stamps are evicted past it. */
    static final int SUPPRESSION_CAP = 256;
    /** Stale-suppression horizon (7 days) used for eviction and pruning. */
    static final long STALE_SUPPRESSION_MILLIS = 7L * 24 * 3600 * 1000;

    private final ConfigService configService;
    private final GoldenReplayTargets replayTargets;
    private final GoldenPipelineChangeWatch changeWatch;
    private final GoldenReplayRouteClient routeClient;
    private final JobRunner jobRunner;

    /** target key → "fingerprint|epochMillis" of the last dispatch attempt. */
    private final Map<String, String> suppression = new ConcurrentHashMap<>();

    public GoldenPipelineReplayScheduler(ConfigService configService, GoldenReplayTargets replayTargets,
                                         GoldenPipelineChangeWatch changeWatch,
                                         GoldenReplayRouteClient routeClient,
                                         JobRunner jobRunner) {
        this.configService = configService;
        this.replayTargets = replayTargets;
        this.changeWatch = changeWatch;
        this.routeClient = routeClient;
        this.jobRunner = jobRunner;
    }

    @SchedulerLock(name = "goldenPipelineReplayDispatch", lockAtMostFor = "PT2H")
    @Scheduled(cron = "${testpike.golden.pipeline-replay-cron:0 45 4 * * *}")
    public void dispatchDueReplays() {
        scanAndDispatch();
    }

    /** One scan: read the switch, enumerate registered targets, dispatch the due ones. */
    void scanAndDispatch() {
        if (!enabled()) {
            return;
        }
        long projectId = readLong(KEY_PROJECT, 0L);
        List<RouteReplayTarget> targets;
        try {
            targets = replayTargets.registeredTargets();
        } catch (Exception registryFailure) {
            log.warn("golden pipeline replay targets unavailable ({}), skipping this scan",
                    registryFailure.getMessage());
            jobRunner.alert("goldenPipelineReplayDispatch", registryFailure);
            return;
        }
        for (RouteReplayTarget target : targets) {
            dispatchOne(projectId, target);
        }
    }

    private void dispatchOne(long projectId, RouteReplayTarget target) {
        GoldenPipelineWatchView view;
        try {
            view = changeWatch.watch(projectId, target.domain(), target.templateName());
        } catch (Exception watchFailure) {
            log.warn("golden pipeline watch failed domain={} template={}: {}",
                    target.domain(), target.templateName(), watchFailure.getMessage());
            return;
        }
        if (!view.needsReplay()) {
            return;
        }
        if (!dueToDispatch(target.domain() + "/" + target.templateName(), view.currentFingerprint())) {
            return;
        }
        try {
            routeClient.runPipelineReplay(target.domain(), target.templateName(), projectId);
            log.info("golden pipeline replay dispatched domain={} template={} project={} fingerprint={}",
                    target.domain(), target.templateName(), projectId, view.currentFingerprint());
        } catch (Exception dispatchFailure) {
            log.warn("golden pipeline replay dispatch failed domain={} template={}: {}",
                    target.domain(), target.templateName(), dispatchFailure.getMessage());
        }
    }

    /**
     * Attempt-level suppression: dispatch only when the target never fired,
     * its fingerprint moved (new inputs owe a new measurement regardless of
     * the window) or the cooldown elapsed. The attempt — not the outcome —
     * starts the cooldown, so a down leg cannot turn the scan into a retry
     * storm; the next window retries.
     */
    private boolean dueToDispatch(String key, String fingerprint) {
        long now = Instant.now().toEpochMilli();
        long cooldownMillis = Math.max(0L, readLong(KEY_COOLDOWN, DEFAULT_COOLDOWN_MINUTES)) * 60_000L;
        String stamp = suppression.get(key);
        if (stamp != null && stamp.startsWith(fingerprint + "|")) {
            long lastAttempt = stampTime(stamp);
            if (lastAttempt >= 0 && now - lastAttempt < cooldownMillis) {
                return false;
            }
        }
        evictStaleAndReserve(now);
        suppression.put(key, fingerprint + "|" + now);
        return true;
    }

    private void evictStaleAndReserve(long now) {
        suppression.entrySet().removeIf(entry -> {
            long at = stampTime(entry.getValue());
            return at < 0 || now - at > STALE_SUPPRESSION_MILLIS;
        });
        while (suppression.size() >= SUPPRESSION_CAP) {
            suppression.entrySet().stream()
                    .min(Comparator.comparingLong(entry -> stampTime(entry.getValue())))
                    .ifPresent(oldest -> suppression.remove(oldest.getKey()));
        }
    }

    private static long stampTime(String stamp) {
        int sep = stamp.indexOf('|');
        if (sep < 0) {
            return -1L;
        }
        try {
            return Long.parseLong(stamp.substring(sep + 1));
        } catch (NumberFormatException malformed) {
            return -1L;
        }
    }

    private boolean enabled() {
        String raw = configService.getValue(KEY_ENABLED, "0");
        return "1".equals(raw) || "true".equalsIgnoreCase(raw);
    }

    private long readLong(String key, long fallback) {
        String raw = configService.getValue(key, String.valueOf(fallback));
        try {
            return Long.parseLong(raw.trim());
        } catch (RuntimeException malformed) {
            log.warn("config key {} reads \"{}\" which is not a number; falling back to {}",
                    key, raw, fallback);
            return fallback;
        }
    }
}
