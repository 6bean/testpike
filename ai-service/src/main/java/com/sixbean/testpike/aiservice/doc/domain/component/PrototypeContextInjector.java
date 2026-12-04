package com.sixbean.testpike.aiservice.doc.domain.component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fuses linked prototype-picture summaries into the text blocks a Map round
 * sees. A picture that the matching ledger already took effect on describes
 * fields, navigation and validation hints no prose paragraph repeats, so the
 * extraction plane reads them as extra evidence; an unconfirmed candidate
 * never reaches this class (the ledger read side filters by status).
 * <p>Two hot-key ceilings keep the fusion budget-safe instead of silently
 * truncating the model input mid-sentence:
 * <ul>
 * <li>topK pictures per chunk — beyond the ceiling the picture is not
 * named at all, matching the ledger's per-chunk ranking;</li>
 * <li>maxChars of summary text per chunk — the first pictures that fit ride
 * with their full card, every further picture is externalized to a bare
 * reference {@code [img#ID]} the model may still cite as a source anchor.
 * A reference costs a dozen characters yet keeps the requirement-point
 * attribution honest.</li>
 * </ul>
 * Pure function over already-resolved config values: the caller reads the
 * hot keys, this class never hits the database (test seam for the whole
 * fusion rule set).
 */
public final class PrototypeContextInjector {

    private static final Logger log = LoggerFactory.getLogger(PrototypeContextInjector.class);

    /** Hot key (bool, factory on): fuse linked picture summaries into Map-round blocks. */
    public static final String KEY_ENABLED = "ai.doc.image-digest.enabled";
    /** Hot key (int, factory 3): linked pictures fused per text chunk. */
    public static final String KEY_TOP_K = "ai.doc.image-digest.top-k";
    /** Hot key (int, factory 1200): summary characters fused per text chunk. */
    public static final String KEY_MAX_CHARS = "ai.doc.image-digest.max-chars";
    public static final int DEFAULT_TOP_K = 3;
    public static final int DEFAULT_MAX_CHARS = 1200;
    static final String SECTION_HEAD = "\n【原型图摘要】";

    private PrototypeContextInjector() {
    }

    /**
     * Appends the picture section to every chunk map that owns linked
     * digests; chunks without digests keep their content byte-identical, so
     * documents with no pictures (and legacy pdf/md flows) ride the exact
     * old prompt. Digest rows arrive ordered by (chunk id, rank) from the
     * ledger door but the grouping here is defensive, not positional.
     *
     * @param chunks    chunk maps carrying numeric "id" and String "content"
     * @param digests   digest maps with keys chunkId/imageId/anchorHeading/summary
     * @param topK      per-chunk picture ceiling (non-positive falls to default)
     * @param maxChars  per-chunk summary character budget (non-positive = no budget)
     */
    public static void inject(List<Map<String, Object>> chunks,
                              List<Map<String, Object>> digests,
                              int topK, int maxChars) {
        if (chunks == null || chunks.isEmpty() || digests == null || digests.isEmpty()) {
            return;
        }
        int k = topK > 0 ? topK : DEFAULT_TOP_K;
        Map<Long, List<Map<String, Object>>> byChunk = new HashMap<>();
        for (Map<String, Object> d : digests) {
            long chunkId = asLong(d.get("chunkId"));
            if (chunkId > 0) {
                byChunk.computeIfAbsent(chunkId, x -> new ArrayList<>()).add(d);
            }
        }
        int fusedChunks = 0;
        int fullCards = 0;
        int externalized = 0;
        for (Map<String, Object> chunk : chunks) {
            List<Map<String, Object>> mine = byChunk.get(asLong(chunk.get("id")));
            if (mine == null || mine.isEmpty()) {
                continue;
            }
            fusedChunks++;
            StringBuilder section = new StringBuilder(SECTION_HEAD);
            int budget = maxChars > 0 ? maxChars : Integer.MAX_VALUE;
            int used = 0;
            int taken = 0;
            for (Map<String, Object> d : mine) {
                if (taken >= k) {
                    break;
                }
                taken++;
                String ref = "[img#" + asLong(d.get("imageId")) + "] ";
                String summary = String.valueOf(d.getOrDefault("summary", ""));
                if (used + ref.length() + summary.length() <= budget) {
                    section.append('\n').append(ref).append(summary);
                    used += ref.length() + summary.length();
                    fullCards++;
                } else {
                    // over budget: the card is externalized to a citable
                    // anchor instead of a mid-sentence cut
                    section.append('\n').append(ref).append("（摘要超出注入预算，未随块注入，引用编号即可）");
                    externalized++;
                }
            }
            chunk.put("content", String.valueOf(chunk.get("content")) + section);
        }
        // Window-time coverage ledger: the golden triage reads these numbers
        // to tell "cards never reached the injector" apart from "cards were
        // fused but the model ignored them". Pure observability, one info
        // line per Map round, no business surface depends on it.
        log.info("Prototype picture fusion fusedChunks={} fullCards={} "
                 + "externalized={} digests={} chunks={}",
                 fusedChunks, fullCards, externalized, digests.size(), chunks.size());
    }

    private static long asLong(Object raw) {
        if (raw instanceof Number n) {
            return n.longValue();
        }
        try {
            return raw == null ? 0L : Long.parseLong(raw.toString().trim());
        } catch (NumberFormatException notNumeric) {
            return 0L;
        }
    }
}
