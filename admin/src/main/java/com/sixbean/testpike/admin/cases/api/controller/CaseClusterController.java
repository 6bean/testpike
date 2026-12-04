package com.sixbean.testpike.admin.cases.api.controller;

import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.cases.api.dto.CaseClusterView;
import com.sixbean.testpike.admin.cases.api.dto.CaseView;
import com.sixbean.testpike.admin.cases.app.component.CaseClusterAssembler;
import com.sixbean.testpike.admin.cases.infrastructure.remote.client.CoreCaseClient;
import com.sixbean.testpike.admin.config.api.dto.ConfigView;
import com.sixbean.testpike.admin.config.infrastructure.remote.client.ConfigClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.util.TitleIdempotentMerge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


/**
 * Read-only similar-cluster view of the review queue.
 *
 * <p>Cases come from the same list channel as the queue itself (one query
 * source, same scope rules); the grouping rides the shared similarity piece.
 * Nothing here writes: acting on a cluster still goes through the existing
 * review endpoints of a single case.
 */
@RestController
@RequestMapping("/api/v1/cases")
public class CaseClusterController {

    private static final Logger log = LoggerFactory.getLogger(CaseClusterController.class);

    /** Similarity cut shared with generation-time de-duplication. */
    static final String THRESHOLD_KEY = "ai.gen.case-dedup-threshold";
    /** Factory cut carried by the seed row of {@link #THRESHOLD_KEY}. */
    static final double FACTORY_THRESHOLD = 0.90;
    private static final int MAX_SCAN_ROWS = 1000;
    private static final int MAX_CLUSTERS = 200;

    private final CoreCaseClient coreCaseClient;
    private final ConfigClient configClient;
    private final ProjectAccessGuard guard;
    private final CaseClusterAssembler assembler;

    public CaseClusterController(CoreCaseClient coreCaseClient, ConfigClient configClient,
                                 ProjectAccessGuard guard, CaseClusterAssembler assembler) {
        this.coreCaseClient = coreCaseClient;
        this.configClient = configClient;
        this.guard = guard;
        this.assembler = assembler;
    }

    @RequirePermission("perm:case:similarity-hint")
    @GetMapping("/similar-clusters")
    public Response<List<CaseClusterView>> similarClusters(
            @RequestParam long projectId,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "500") int scanLimit,
            @RequestParam(defaultValue = "50") int clusterLimit) {
        guard.assertCanView(UserContext.current(), projectId);
        int safeScan = Math.min(Math.max(scanLimit, 1), MAX_SCAN_ROWS);
        int safeClusterLimit = Math.min(Math.max(clusterLimit, 1), MAX_CLUSTERS);
        PageView<CaseView> page = coreCaseClient.listCases(projectId, status, keyword, null, null,
                null, null, null, null, null, 1, safeScan, null, 0L, null, null, null);
        List<CaseView> rows = page == null ? null : page.list();
        return Response.builderSuccess(assembler.assemble(rows, resolveThreshold(), safeClusterLimit));
    }

    /**
     * Threshold read: the configured cut wins, an unreachable config channel or a
     * missing row falls back to the factory cut so the panel still renders.
     */
    private double resolveThreshold() {
        try {
            for (ConfigView view : configClient.list(null)) {
                if (view != null && THRESHOLD_KEY.equals(view.configKey())) {
                    return TitleIdempotentMerge.parseThreshold(view.configValue(), FACTORY_THRESHOLD);
                }
            }
        } catch (RuntimeException unavailable) {
            log.warn("Case cluster threshold is unavailable, using the factory cut: {}", unavailable.getMessage());
        }
        return FACTORY_THRESHOLD;
    }
}
