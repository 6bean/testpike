package com.sixbean.testpike.admin.cluster.api.controller;

import com.sixbean.testpike.admin.cluster.api.dto.ClusterCommandView;
import com.sixbean.testpike.admin.cluster.api.dto.PlatformUpgradeDispatchRequest;
import com.sixbean.testpike.admin.cluster.infrastructure.remote.client.CoreClusterCommandClient;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Fleet command ledger port (management-plane projection of the command rows the
 * protocol plane already produces; the lifecycle audit rows behind them ride the
 * existing audit chain, this bridge adds no second verdict — red line 6, R40).
 * <p>Permission reuses perm:project:executor-pool for reads (same plane as the
 * executor fleet page); the one write verb carries its own key
 * perm:cluster:platform:upgrade and forwards onto core's enqueue gate. Status
 * filtering, ordering and windowing stay in core; the receipt and progress
 * sentences cross unchanged so the UI shows exactly what the protocol plane
 * recorded.
 */
@RestController
@RequestMapping("/api/v1/cluster/commands")
public class ClusterCommandController {

    private final CoreClusterCommandClient coreClusterCommandClient;

    public ClusterCommandController(CoreClusterCommandClient coreClusterCommandClient) {
        this.coreClusterCommandClient = coreClusterCommandClient;
    }

    /** Command list; absent targetExecutorId spans the whole fleet as core defines it. */
    @GetMapping
    @RequirePermission("perm:project:executor-pool")
    public Response<List<ClusterCommandView>> list(
            @RequestParam(name = "targetExecutorId", required = false) Long targetExecutorId) {
        return Response.builderSuccess(coreClusterCommandClient.list(targetExecutorId));
    }

    /**
     * Dispatch a platform self-upgrade for one enrolled host.
     * <p>The UI's repeated-click guard ends here: core's in-flight join answers
     * with the live command row when an upgrade for this host is still running,
     * so an idempotent double dispatch never queues a second pipeline run.
     * Existing upgrade data on the host is preserved by the replayed migration
     * ledger — the destructive-path backups stay inside the upgrade recipe.
     */
    @PostMapping("/platform-upgrade")
    @RequirePermission("perm:cluster:platform:upgrade")
    public Response<ClusterCommandView> dispatchPlatformUpgrade(
            @RequestBody PlatformUpgradeDispatchRequest request) {
        if (request.targetTokenId() == null) {
            throw new ServiceException(
                    "A platform upgrade must name the target host token id (none was provided): open Upgrade Center -> "
                    + "Platform upgrade, pick a host that is already in the pool, and dispatch again; if no token has "
                    + "been issued for that host, issue one on the Pool tokens page first.",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("admin.upgradeNeedsHostToken");
        }
        return Response.builderSuccess(coreClusterCommandClient
                .enqueuePlatformUpgrade(request.targetTokenId(), request.targetVersion()));
    }
}
