package com.sixbean.testpike.aiservice.judge.domain.service;

import com.sixbean.testpike.aiservice.judge.api.dto.VariantExpandRequest;
import com.sixbean.testpike.aiservice.judge.api.dto.VariantStrategyView;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;

import java.util.List;

/**
 * Orchestration door of the judge variant expansion (batch a set of source
 * rows through registered strategies, write the produced rows through the
 * core publish door with generation lineage). The run is asynchronous: the
 * submit face answers the batch id immediately, progress streams through the
 * shared tail-window event door, and a failed batch publishes nothing.
 */
public interface VariantExpansionService {

    /** Validates the request, opens the batch and books the accepted event. */
    String submit(VariantExpandRequest request);

    /** Cursor window of one batch's process events, replay-idempotent. */
    List<TaskProcessEvent> events(String batchId, long cursor, int limit);

    /**
     * Registered strategy rows in catalog order, each with the live switch
     * state the submit door will honor. Adding a catalog row reaches the page
     * through this door with no code change.
     */
    List<VariantStrategyView> strategies();
}
