package com.sixbean.testpike.aiservice.vision.domain.component;

import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Archive seam of the vision re-run material.
 *
 * <p>A face calls this at the moment it hands a picture to the model, so the
 * exact bytes can be sent again later without the original caller still holding
 * them. Three bounds keep the archive finite: a per-payload size budget (an
 * over-budget payload keeps only a marker row with its digest and byte count),
 * a per-target row cap, and retention days. Storing is a side channel: a fault
 * answers {@link #NO_ROW} and never fails the vision run.
 */
@Component
public class VisionMaterialArchive {

    /** Archive token meaning nothing was stored. */
    public static final long NO_ROW = 0L;

    /** Factory default of the per-payload size budget in bytes. */
    public static final int DEFAULT_MAX_BYTES = 8 * 1024 * 1024;

    /** Factory default of the retention in days. */
    public static final int DEFAULT_RETENTION_DAYS = 30;

    /** Factory default of the rows kept per function target. */
    public static final int DEFAULT_MAX_PER_TARGET = 20;

    /** Setting key: per-payload size budget in bytes. */
    public static final String KEY_MAX_BYTES = "vision.material.max-bytes";

    /** Setting key: retention days of archived material. */
    public static final String KEY_RETENTION_DAYS = "retention.vision-material-days";

    /** Setting key: rows kept per function target. */
    public static final String KEY_MAX_PER_TARGET = "vision.material.max-per-target";

    private static final Logger log = LoggerFactory.getLogger(VisionMaterialArchive.class);

    /** Bound of the stored input context: a longer one is dropped, never truncated mid-JSON. */
    static final int MAX_CONTEXT_CHARS = 8192;

    private static final ObjectMapper JSON = new ObjectMapper();

    private final VisionMaterialStore store;

    private final VisionMaterialSettings settings;

    public VisionMaterialArchive(VisionMaterialStore store) {
        this(store, null);
    }

    @Autowired
    public VisionMaterialArchive(VisionMaterialStore store, VisionMaterialSettings settings) {
        this.store = store;
        this.settings = settings;
    }

    /**
     * Archive one payload under the current hot policy; the faces call this
     * right before they hand the picture to the model, so the exact bytes stay
     * re-runnable after the caller lets go of them.
     */
    public long archive(String feature, String targetType, String targetId, String mime,
                        byte[] payload) {
        return archive(feature, targetType, targetId, mime, payload,
                settings == null ? null : settings.policy());
    }

    /**
     * Archive one payload and answer its row id, or {@link #NO_ROW} when there
     * was nothing to store or the write failed.
     */
    public long archive(String feature, String targetType, String targetId, String mime,
                        byte[] payload, Policy policy) {
        return archiveInternal(0L, feature, targetType, targetId, mime, payload, policy, null);
    }

    /**
     * Archive one payload for one ledger row together with the face input
     * context, so a re-run rebuilds the very same request instead of a weaker
     * one. The context is bounded: an oversized context is dropped with a
     * warning rather than growing the row without limit.
     */
    public long archiveForRun(long runId, String feature, String targetType, String targetId,
                              String mime, byte[] payload, Map<String, Object> context) {
        return archiveInternal(runId, feature, targetType, targetId, mime, payload,
                settings == null ? null : settings.policy(), contextJson(context));
    }

    private long archiveInternal(long runId, String feature, String targetType, String targetId,
                                 String mime, byte[] payload, Policy policy, String contextJson) {
        if (payload == null || payload.length == 0 || feature == null || targetId == null) {
            return NO_ROW;
        }
        Policy effective = policy == null ? new Policy(null, null, null) : policy.normalized();
        String digest = VisionRunRecorder.digest(payload);
        boolean truncated = payload.length > effective.maxBytes();
        byte[] compressed = truncated ? null : gzip(payload);
        Instant expiresAt = Instant.now().plus(effective.retentionDays(), ChronoUnit.DAYS);
        long id = store.insert(feature, targetType, targetId,
                mime == null || mime.isBlank() ? "application/octet-stream" : mime,
                digest, payload.length,
                compressed == null ? null : compressed.length, truncated, compressed,
                runId, contextJson, expiresAt);
        if (id == NO_ROW) {
            return NO_ROW;
        }
        if (truncated) {
            log.info("vision material over budget feature={} target={} bytes={} limit={};"
                            + " material row={} keeps only the marker, a re-run will explain the size",
                    feature, targetId, payload.length, effective.maxBytes(), id);
        }
        store.pruneTarget(feature, targetType, targetId, effective.maxPerTarget());
        return id;
    }

    /**
     * Archive one inline base64 payload as the face received it. A payload that
     * cannot be decoded is skipped with a warning: the archive is a side
     * channel and never takes the vision run down with it.
     */
    public long archiveInlineBase64(String feature, String targetType, String targetId, String mime,
                                    String inlineBase64) {
        if (inlineBase64 == null || inlineBase64.isBlank()) {
            return NO_ROW;
        }
        try {
            return archive(feature, targetType, targetId, mime,
                    java.util.Base64.getMimeDecoder().decode(inlineBase64));
        } catch (IllegalArgumentException undecodable) {
            log.warn("vision material feature={} target={} is not decodable base64, archive skipped",
                    feature, targetId);
            return NO_ROW;
        }
    }

    /**
     * Archive one inline base64 payload for one ledger row, with the face input
     * context a re-run needs; a payload that cannot be decoded is skipped.
     */
    public long archiveInlineBase64ForRun(long runId, String feature, String targetType,
                                          String targetId, String mime, String inlineBase64,
                                          Map<String, Object> context) {
        if (inlineBase64 == null || inlineBase64.isBlank()) {
            return NO_ROW;
        }
        try {
            return archiveForRun(runId, feature, targetType, targetId, mime,
                    java.util.Base64.getMimeDecoder().decode(inlineBase64), context);
        } catch (IllegalArgumentException undecodable) {
            log.warn("vision material feature={} target={} is not decodable base64, archive skipped",
                    feature, targetId);
            return NO_ROW;
        }
    }

    /** Read one archived payload; empty when it is gone, swept, or never existed. */
    public Optional<ArchivedMaterial> load(long id) {
        return store.find(id).map(row -> {
            if (row.truncated() || row.contentGzip() == null) {
                return new ArchivedMaterial(row.mime(), new byte[0], row.digest(), true);
            }
            return new ArchivedMaterial(row.mime(), gunzip(row.contentGzip()), row.digest(), false);
        });
    }

    /**
     * Read every payload archived for one ledger row, oldest first, each with
     * the input context it was stored with; empty when nothing was kept, so the
     * caller can say the material is gone instead of re-running on nothing.
     */
    public List<RunMaterial> loadForRun(long runId) {
        return store.findByRun(runId).stream().map(row -> {
            Map<String, Object> context = parseContext(row.contextJson());
            if (row.truncated() || row.contentGzip() == null) {
                return new RunMaterial(row.mime(), new byte[0], row.digest(), true, context);
            }
            return new RunMaterial(row.mime(), gunzip(row.contentGzip()), row.digest(), false, context);
        }).toList();
    }

    private static String contextJson(Map<String, Object> context) {
        if (context == null || context.isEmpty()) {
            return null;
        }
        try {
            String json = JSON.writeValueAsString(context);
            if (json.length() > MAX_CONTEXT_CHARS) {
                log.warn("vision material context of {} chars exceeds the {} char bound, dropped;"
                                + " consequence=a re-run rebuilds the request without it",
                        json.length(), MAX_CONTEXT_CHARS);
                return null;
            }
            return json;
        } catch (JsonProcessingException e) {
            log.warn("vision material context is not serializable ({}), dropped;"
                    + " consequence=a re-run rebuilds the request without it", e.getOriginalMessage());
            return null;
        }
    }

    private static Map<String, Object> parseContext(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return JSON.readValue(json, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException e) {
            log.warn("vision material context is unreadable ({}); consequence=the re-run rebuilds"
                    + " a request without it", e.getOriginalMessage());
            return Map.of();
        }
    }

    /** Delete every payload whose retention deadline has passed; answers the removed count. */
    public int expireBefore(Instant cutoff) {
        return store.expireBefore(cutoff);
    }

    /** Resolve a retention cutoff from the retention-day setting. */
    public static Instant cutoffOf(int retentionDays, Instant now) {
        int days = retentionDays <= 0 ? DEFAULT_RETENTION_DAYS : retentionDays;
        return now.minus(days, ChronoUnit.DAYS);
    }

    private static byte[] gzip(byte[] payload) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, payload.length / 2));
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(payload);
        } catch (IOException e) {
            throw new UncheckedIOException("vision material compression failed", e);
        }
        return out.toByteArray();
    }

    private static byte[] gunzip(byte[] compressed) {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            return gzip.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("vision material decompression failed", e);
        }
    }

    /**
     * One archive policy: the size budget, retention days and per-target row cap.
     * A non-positive value falls back to its factory default, so a misconfigured
     * setting cannot silently disable a bound.
     */
    public record Policy(Integer maxBytes, Integer retentionDays, Integer maxPerTarget) {

        public Policy normalized() {
            return new Policy(
                    maxBytes == null || maxBytes <= 0 ? DEFAULT_MAX_BYTES : maxBytes,
                    retentionDays == null || retentionDays <= 0 ? DEFAULT_RETENTION_DAYS : retentionDays,
                    maxPerTarget == null || maxPerTarget <= 0 ? DEFAULT_MAX_PER_TARGET : maxPerTarget);
        }
    }

    /** One archived payload as read back: the bytes plus what they were. */
    public record ArchivedMaterial(String mime, byte[] bytes, String digest, boolean truncated) {
    }

    /** One archived payload of a ledger run plus the face input context a re-run needs. */
    public record RunMaterial(String mime, byte[] bytes, String digest, boolean truncated,
                              Map<String, Object> context) {
    }
}
