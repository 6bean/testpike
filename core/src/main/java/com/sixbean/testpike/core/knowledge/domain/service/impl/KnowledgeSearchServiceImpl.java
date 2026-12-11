package com.sixbean.testpike.core.knowledge.domain.service.impl;

import com.sixbean.testpike.core.knowledge.domain.service.KnowledgeSearchService;
import com.sixbean.testpike.core.knowledge.infrastructure.remote.client.AiServiceKnowledgeClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Forwarding orchestration for knowledge search.
 *
 * <p>No second validation and no second result shaping lives here: the ai leg already refuses a
 * missing project or an empty query with its own code, and it already ranks and trims the passage
 * list — re-checking either would be a second declaration that goes stale. This service exists so
 * the controller has a domain face to call and so the remote hop has one named owner.
 */
@Service
public class KnowledgeSearchServiceImpl implements KnowledgeSearchService {

    private final AiServiceKnowledgeClient knowledgeClient;

    public KnowledgeSearchServiceImpl(AiServiceKnowledgeClient knowledgeClient) {
        this.knowledgeClient = knowledgeClient;
    }

    @Override
    public List<Map<String, Object>> search(long projectId, String query, String scene, Integer topK,
                                            Long taskId) {
        return knowledgeClient.search(projectId, query, scene, topK, taskId);
    }
}
