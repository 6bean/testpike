package com.sixbean.testpike.core.requirement.api.dto;

import java.util.List;

/**
 * Evidence anchor captured at adoption time :
 * the verbatim excerpt and its source chunk ids stored on the requirement
 * row so the generation chain can later pull the original text block
 * without re-parsing document previews. A fully-empty anchor means
 * "unanchored" - manual points keep byte-for-byte the old behaviour.
 *
 * @param documentId source document id (tp_document.id)
 * @param chunkIds source chunk row ids (tp_document_chunk.id; empty when
 * the excerpt could not be attributed to a chunk)
 * @param evidence verbatim supporting excerpt given by the model at
 * extraction time (null when the model gave none)
 * @param imageIds prototype-picture asset ids (tp_document_image.id) cited
 * by {@code [img#ID]} references inside the evidence and verified to belong
 * to the same document; null when nothing was cited, so anchors written
 * before the picture channel keep their exact legacy key set
 * @param anchors joint-extraction multi-source entries (P batch): one
 * per contributing document of a document set; null for every single-source
 * anchor, which the read-side {@link #effectiveSources()} normalises into a
 * one-entry list - the single fallback point, consumers never re-assemble it
 */
public record RequirementSourceAnchor(Long documentId, List<Long> chunkIds,
                                      String evidence, List<Long> imageIds,
                                      List<RequirementAnchorSource> anchors) {

    /** Pre-picture anchor form: no imageIds branch is ever grown for it. */
    public RequirementSourceAnchor(Long documentId, List<Long> chunkIds, String evidence) {
        this(documentId, chunkIds, evidence, null, null);
    }

    /** Pre-joint anchor form: no anchors branch is ever grown for it. */
    public RequirementSourceAnchor(Long documentId, List<Long> chunkIds,
                                   String evidence, List<Long> imageIds) {
        this(documentId, chunkIds, evidence, imageIds, null);
    }

    /**
     * Single read-side normalisation point: multi-source anchors answer their
     * own entries; a legacy single-source anchor answers a synthesised
     * one-entry list; a picture-only or fully-empty anchor answers empty.
     * Every consumer of "which documents does this point cite" must go
     * through this method (no second assembly anywhere in the chain).
     */
    public List<RequirementAnchorSource> effectiveSources() {
        if (anchors != null && !anchors.isEmpty()) {
            return List.copyOf(anchors);
        }
        boolean hasText = (chunkIds != null && !chunkIds.isEmpty())
                || (evidence != null && !evidence.isBlank());
        if (documentId != null || hasText) {
            return List.of(new RequirementAnchorSource(documentId,
                    chunkIds == null ? List.of() : List.copyOf(chunkIds), evidence));
        }
        return List.of();
    }

    /** Drops shape-invalid joint entries before landing: an anchor that points
     *  at no block (missing document id or empty chunk list) can never be
     *  walked back to source, so it is removed rather than landed or guessed.
     *  Order-preserving, first-attribution order kept. Single source of the
     *  legality rule - the confirm gate and the landing factory both read it
     *  here, no second variant of the check exists. */
    public static List<RequirementAnchorSource> sanitizeSources(List<RequirementAnchorSource> sources) {
        if (sources == null || sources.isEmpty()) {
            return List.of();
        }
        List<RequirementAnchorSource> kept = new java.util.ArrayList<>();
        for (RequirementAnchorSource source : sources) {
            if (source == null || source.documentId() == null
                    || source.chunkIds() == null || source.chunkIds().isEmpty()) {
                continue;
            }
            kept.add(new RequirementAnchorSource(source.documentId(),
                    List.copyOf(source.chunkIds()), source.evidence()));
        }
        return List.copyOf(kept);
    }

    /** Joint landing form: the sanitised multi-source entries travel next to
     *  the legacy single-source keys. When nothing valid remains the anchors
     *  branch stays absent, so a legacy item serialises byte-for-byte the old
     *  key set. The no-anchor rule now also counts a valid multi-source entry:
     *  an item anchored only through the joint channel is not "no anchor". */
    public static RequirementSourceAnchor ofNullable(Long documentId, Long chunkId, String evidence,
                                                     List<Long> imageIds,
                                                     List<RequirementAnchorSource> anchorSources) {
        List<Long> chunkIds = chunkId == null ? List.of() : List.of(chunkId);
        List<Long> ownedImages = imageIds == null || imageIds.isEmpty() ? null : List.copyOf(imageIds);
        List<RequirementAnchorSource> sources = sanitizeSources(anchorSources);
        List<RequirementAnchorSource> anchors = sources.isEmpty() ? null : sources;
        if (documentId == null && chunkIds.isEmpty() && anchors == null
                && (evidence == null || evidence.isBlank()) && ownedImages == null) {
            return null;
        }
        return new RequirementSourceAnchor(documentId, chunkIds, evidence, ownedImages, anchors);
    }

    /** Returns null when there is no anchor information at all - the single-source
     *  emptiness rule so no call site writes its own variant of the check. */
    public static RequirementSourceAnchor ofNullable(Long documentId, Long chunkId, String evidence) {
        return ofNullable(documentId, chunkId, evidence, null);
    }

    /** Same emptiness rule with the picture branch: null documentId, empty
     *  chunk ids, blank evidence and no cited images together mean no anchor;
     *  an empty or null image list is normalised to the absent key. */
    public static RequirementSourceAnchor ofNullable(Long documentId, Long chunkId, String evidence,
                                                     List<Long> imageIds) {
        List<Long> chunkIds = chunkId == null ? List.of() : List.of(chunkId);
        List<Long> ownedImages = imageIds == null || imageIds.isEmpty() ? null : List.copyOf(imageIds);
        if (documentId == null && chunkIds.isEmpty()
                && (evidence == null || evidence.isBlank()) && ownedImages == null) {
            return null;
        }
        return new RequirementSourceAnchor(documentId, chunkIds, evidence, ownedImages);
    }
}
