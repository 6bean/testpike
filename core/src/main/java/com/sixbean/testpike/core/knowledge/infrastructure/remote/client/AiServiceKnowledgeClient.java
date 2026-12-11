package com.sixbean.testpike.core.knowledge.infrastructure.remote.client;

import java.util.List;
import java.util.Map;

/**
 * ai-service knowledge search door client.
 *
 * <p>The retrieval implementation lives in the ai-service process: chunk fetching, fusion of the
 * project and global chains, rerank and hit recording are that leg's own contract. Core keeps a
 * forwarding door so the capability registration still points at a route this process serves
 * (the endpoint catalog reads live request mappings, and a row that names a foreign process would
 * need a second truth source for "does this route exist").
 *
 * <p>The reply stays unparsed: the ranked passage list rides back exactly as the ai leg shaped it,
 * and refusals carry that leg's own code and message.
 */
public interface AiServiceKnowledgeClient {

    /**
     * One search hop. Optional fields may be null (the ai leg applies its own defaults); the two
     * required fields are named in the refusal when missing.
     *
     * @return ranked passages, each a map with the chunk id, text, score and source document
     */
    List<Map<String, Object>> search(Long projectId, String query, String scene, Integer topK,
                                     Long taskId);
}
