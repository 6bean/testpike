package com.sixbean.testpike.core.document.api.dto;

/**
 * One document waiting for the semantic rescan leg: its transcribed picture
 * summaries own no semantic ledger row yet while the chapter chunks they
 * would match against already exist. The owning project id rides along
 * because the ai-service retrieval leg searches within a project.
 */
public record ImageMatchRescanCandidate(long documentId, long projectId) {
}
