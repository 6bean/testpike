package com.sixbean.testpike.admin.knowledge.infrastructure.remote.client;

import com.sixbean.testpike.admin.ai.api.dto.AiTaskEventView;
import com.sixbean.testpike.admin.knowledge.api.dto.KnowledgeRebuildRunView;
import com.sixbean.testpike.admin.knowledge.api.dto.KnowledgeSearchHit;

import java.util.List;


public interface KnowledgeAiClient {

    /**
     * Starts a full rebuild off the request thread; the answer carries the run
     * token the page polls with. {@code forceAll=true} re-embeds every active
     * document even when nothing changed. A start issued while a run is in
     * flight answers that same run.
     */
    KnowledgeRebuildRunView startRebuild(boolean forceAll);

    /** Snapshot of one run (null when the token is unknown or superseded). */
    KnowledgeRebuildRunView rebuildRun(String runToken);

    /** One cursor window of the run's process events, ascending by cursor. */
    List<AiTaskEventView> rebuildEvents(String runToken, long cursor, int limit);

    List<KnowledgeSearchHit> search(Long projectId, String query, String scene, Integer topK);
}
