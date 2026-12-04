package com.sixbean.testpike.admin.knowledge.api.dto;

/**
 * One knowledge ledger row the ai-service rebuild run skipped because its
 * content is over the embedding model's single-document input cap. Mirrors the
 * ai-service DTO field names so the bridge deserializes without a mapper.
 */
public record KnowledgeOversizedSkipView(long docId, String title, int contentChars) {
}
