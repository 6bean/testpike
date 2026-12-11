package com.sixbean.testpike.core.knowledge.domain.service;

import java.util.List;
import java.util.Map;

/**
 * Knowledge search orchestration: the retrieval itself belongs to the ai-service leg, this service
 * is the core-side face the internal door calls, so the controller never binds a remote client
 * directly (layering: api → domain → infrastructure).
 */
public interface KnowledgeSearchService {

    /**
     * Ranked passages for one query inside one project. Optional arguments may be null; the ai leg
     * owns their defaults and its own refusal wording for the required two.
     */
    List<Map<String, Object>> search(long projectId, String query, String scene, Integer topK,
                                     Long taskId);
}
