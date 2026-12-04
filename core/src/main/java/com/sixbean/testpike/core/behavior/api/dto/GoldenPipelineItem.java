package com.sixbean.testpike.core.behavior.api.dto;

/**
 * One pipeline output item inside a golden-set pipeline comparison :
 * a produced requirement or case from the
 * document-to-requirements-to-cases pipeline, paired with whether it carries a
 * valid evidence anchor back into the source material. Items without an anchor
 * count toward the hallucination rate — the pipeline claimed something it
 * cannot point at. Title matching against the annotation set is normalized
 * server-side, so recording cannot be talked into a nicer number by padding
 * the titles.
 *
 * @param title produced item title as the pipeline emitted it
 * @param evidenceAnchored true when the item carries a resolvable evidence anchor (chunkId or equivalent)
 */
public record GoldenPipelineItem(String title, boolean evidenceAnchored) {
}
