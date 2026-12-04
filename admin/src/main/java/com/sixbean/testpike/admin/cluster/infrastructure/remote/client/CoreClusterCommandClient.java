package com.sixbean.testpike.admin.cluster.infrastructure.remote.client;

import com.sixbean.testpike.admin.cluster.api.dto.ClusterCommandView;

import java.util.List;

/**
 * Read port for the cluster command ledger (admin side of the fleet command surface).
 * Mirrors core GET /internal/cluster/commands; filtering and windowing stay in core.
 */
public interface CoreClusterCommandClient {

    /**
     * Command list projection.
     *
     * @param targetExecutorId optional executor filter; null spans the whole fleet
     *     (the predicate itself is core's single source, never re-implemented here).
     * @return command rows as core gave them.
     */
    List<ClusterCommandView> list(Long targetExecutorId);

    /**
     * Enqueue a platform self-upgrade command for one host token.
     * <p>Thin forwarding onto core POST /internal/cluster/commands/enqueue with
     * the fixed command/target type pair; every gate (pin required, token state,
     * in-flight join) stays in core and the returned row is core's verdict.
     *
     * @param targetTokenId enrollment-token row id bound to the host
     * @param targetVersion pinned release version for the whole-chain upgrade
     * @return the command row core accepted (a live in-flight row is returned
     *     unchanged instead of queueing a duplicate)
     */
    ClusterCommandView enqueuePlatformUpgrade(long targetTokenId, String targetVersion);
}
