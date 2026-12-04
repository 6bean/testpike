package com.sixbean.testpike.admin.cost.app.service.impl;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.cost.api.dto.BreakOverrideInput;
import com.sixbean.testpike.admin.cost.api.dto.BreakOverrideView;
import com.sixbean.testpike.admin.cost.api.dto.BudgetInput;
import com.sixbean.testpike.admin.cost.api.dto.BudgetView;
import com.sixbean.testpike.admin.cost.api.dto.CostOverviewView;
import com.sixbean.testpike.admin.cost.app.service.CostAdminService;
import com.sixbean.testpike.admin.cost.infrastructure.remote.client.CoreCostClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Service;


@Service
public class CostAdminServiceImpl implements CostAdminService {

    private final CoreCostClient coreCostClient;
    private final com.sixbean.testpike.admin.aichat.infrastructure.remote.client.CoreAiChatClient chatClient;
    private final ProjectAccessGuard guard;

    public CostAdminServiceImpl(CoreCostClient coreCostClient,
                                com.sixbean.testpike.admin.aichat.infrastructure.remote.client.CoreAiChatClient chatClient,
                                ProjectAccessGuard guard) {
        this.coreCostClient = coreCostClient;
        this.chatClient = chatClient;
        this.guard = guard;
    }

    @Override
    public CostOverviewView overview(CurrentUser user, String month, Long projectId) {
        if (projectId == null) {
            if (!guard.isAdmin(user)) {
                throw new ServiceException(
                        "Platform-wide cost aggregation is visible to system administrators only: switch to a single project in Cost Center; for a global view, ask an administrator to grant the system administrator role in System Management - Role Management.",
                        BizErrorCode.FORBIDDEN).withMessageKey("admin.costGlobalAggregateAdmin");
            }
        } else {
            guard.assertCanManage(user, projectId);
        }
        return coreCostClient.overview(month, projectId);
    }

    @Override
    public com.sixbean.testpike.admin.aichat.api.dto.ChatSessionUsagePageMirrorView sessionUsage(
            CurrentUser user, String month, Long projectId, int page, int pageSize) {
        // Permission gate mirrors overview (the same E3 posture, not a new spectrum):
        // global = ADMIN only, a named segment = its manager. Core re-validates the
        // month shape and paging bounds fail-closed; this layer keeps zero judgments.
        if (projectId == null) {
            if (!guard.isAdmin(user)) {
                throw new ServiceException(
                        "Platform-wide session attribution is visible to system administrators only: check usage per project in Cost Center (usage per project); for a global view, ask an administrator to grant the system administrator role in System Management - Role Management.",
                        BizErrorCode.FORBIDDEN).withMessageKey("admin.costSessionAttributionAdmin");
            }
        } else {
            guard.assertCanManage(user, projectId);
        }
        return chatClient.usageAttribution(month, projectId, page, pageSize);
    }

    @Override
    public BudgetView getBudget(CurrentUser user, long projectId) {
        guard.assertCanManage(user, projectId);
        return coreCostClient.getBudget(projectId);
    }

    @Override
    public BudgetView putBudget(CurrentUser user, long projectId, BudgetInput input) {
        guard.assertCanManage(user, projectId);
        return coreCostClient.putBudget(user.userId(), projectId, input);
    }

    @Override
    public BreakOverrideView breakOverride(CurrentUser user, long projectId, BreakOverrideInput input) {
        if (!guard.isAdmin(user)) {
            throw new ServiceException(
                        "Temporary breaker recovery is restricted to system administrators: check the project budget level in Cost Center (project budget level) and ask an administrator to handle it; to run it yourself, ask an administrator to grant the system administrator role in System Management - Role Management.",
                        BizErrorCode.FORBIDDEN).withMessageKey("admin.costBreakerRestoreAdmin");
        }
        return coreCostClient.breakOverride(user.userId(), projectId, input);
    }
}
