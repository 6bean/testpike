package com.sixbean.testpike.core.document.api.dto;

/**
 * One semantic-channel candidate handed in by the retrieval leg: which chapter
 * chunk a transcribed prototype picture is suspected to illustrate, and how
 * strong the retrieval evidence is (0..1 similarity).
 */
public record SemanticCandidateItem(Long chunkId, Double confidence) {
}
