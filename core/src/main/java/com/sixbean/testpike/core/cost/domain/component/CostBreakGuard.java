package com.sixbean.testpike.core.cost.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.common.domain.component.AfterCommitExecutor;
import com.sixbean.testpike.core.cost.api.dto.CostGateView;
import com.sixbean.testpike.core.cost.api.dto.CostWaterView;
import com.sixbean.testpike.core.cost.domain.service.CostService;
import com.sixbean.testpike.core.notification.api.dto.NotificationCreateInput;
import com.sixbean.testpike.core.notification.domain.service.NotificationService;
import com.sixbean.testpike.core.project.api.dto.ProjectInfo;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.common.domain.component.ProjectOwners;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;


@Component
public class CostBreakGuard {

    private static final Logger log = LoggerFactory.getLogger(CostBreakGuard.class);

    
    static final String EVENT_ALERT = "COST_BUDGET_ALERT";

    private final CostService costService;
    private final ProjectService projectService;
    private final ProjectOwners projectOwners;
    private final NotificationService notificationService;
    private final AfterCommitExecutor afterCommitExecutor;

    public CostBreakGuard(CostService costService, ProjectService projectService,
                          ProjectOwners projectOwners, NotificationService notificationService,
                          AfterCommitExecutor afterCommitExecutor) {
        this.costService = costService;
        this.projectService = projectService;
        this.projectOwners = projectOwners;
        this.notificationService = notificationService;
        this.afterCommitExecutor = afterCommitExecutor;
    }

    
    public void assertGenerationAllowed(long projectId) {
        CostWaterView water = costService.waterLevel(projectId);
        notifyOnAlert(projectId, water);
        String refusal = refusalOf(water);
        if (refusal != null) {
            throw new ServiceException(refusal, BizErrorCode.COST_BUDGET_EXCEEDED);
        }
    }

    /**
     * Read-only verdict of the same judgement: callers that gate a loop before
     * each spend (the adaptive round generator) ask this instead of re-deriving
     * the policy. A refusal carries the message the generation door would throw.
     */
    public CostGateView gate(long projectId) {
        CostWaterView water = costService.waterLevel(projectId);
        notifyOnAlert(projectId, water);
        String refusal = refusalOf(water);
        return new CostGateView(refusal == null, refusal, water.costCents(), water.budgetCents());
    }

    /** The one place the exhaustion policy lives; null means spending is allowed. */
    private String refusalOf(CostWaterView water) {
        if (water.budgetCents() <= 0) {
            return null;
        }
        boolean exhausted = water.costCents() >= water.budgetCents();
        if (exhausted && water.breakEnabled() && !water.overrideActive()) {
            return "本月 Token 预算已用尽（" // no-cjk-keep: user-facing budget refusal copy, keying waits for the paused i18n batch
                    + CostWaterView.yuan(water.costCents()) + "/" + CostWaterView.yuan(water.budgetCents())
                    + "），AI 生成已暂停；请项目管理员前往「成本中心」页点击「编辑预算」上调月度预算，" // no-cjk-keep: user-facing budget refusal copy
                    + "或设置临时恢复放行当前窗口（到期自动重新暂停）"; // no-cjk-keep: user-facing budget refusal copy
        }
        return null;
    }

    private void notifyOnAlert(long projectId, CostWaterView water) {
        if (water.budgetCents() <= 0) {
            return;
        }
        boolean reachedAlert = water.costCents() * 100 >= water.budgetCents() * water.alertPct();
        if (reachedAlert) {
            afterCommitExecutor.execute(() -> sendAlertQuietly(projectId, water));
        }
    }

    
    private void sendAlertQuietly(long projectId, CostWaterView water) {
        try {
            ProjectInfo project = projectService.get(projectId);
            String day = LocalDate.now().toString();
            String content = "项目「" + (project == null ? projectId : project.name()) + "」本月 Token 成本已达预警水位 "
                    + water.alertPct() + "%（" + CostWaterView.yuan(water.costCents())
                    + "/" + CostWaterView.yuan(water.budgetCents()) + "），达 100% 将暂停 AI 生成，请评估预算。";
            for (Long userId : projectOwners.resolveWithCreator(projectId)) {
                notificationService.create(new NotificationCreateInput(userId, projectId, EVENT_ALERT,
                        "成本预算预警：" + water.alertPct() + "% 水位", content,
                        EVENT_ALERT + ":" + projectId + ":" + day + ":" + userId));
            }
        } catch (RuntimeException e) {
            log.warn("COST_BUDGET_ALERT send failed (projectId={}): {}", projectId, e.getMessage());
        }
    }
}
