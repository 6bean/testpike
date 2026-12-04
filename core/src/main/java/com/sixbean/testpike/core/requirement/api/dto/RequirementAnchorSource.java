package com.sixbean.testpike.core.requirement.api.dto;

import java.util.List;

/**
 * One document-level evidence source inside a requirement anchor (P batch
 * joint extraction): a requirement point extracted from a document set cites
 * one such entry per contributing document. The anchor keeps a list of these
 * entries in its {@code anchors} key; rows written before the joint form
 * carry none and are normalised to a single entry by the anchor itself
 * (single read-side point, never re-assembled per consumer).
 *
 * @param documentId source document row id (tp_document.id)
 * @param chunkIds   source chunk row ids (tp_document_chunk.id, may be empty)
 * @param evidence   verbatim supporting excerpt (null when the model gave none)
 */
public record RequirementAnchorSource(Long documentId, List<Long> chunkIds, String evidence) {

    /** True when this entry carries no locator at all (dropped on read). */
    public boolean empty() {
        return documentId == null
                && (chunkIds == null || chunkIds.isEmpty())
                && (evidence == null || evidence.isBlank());
    }
}
