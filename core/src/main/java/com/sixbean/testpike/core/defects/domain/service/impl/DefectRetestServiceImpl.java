package com.sixbean.testpike.core.defects.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.defects.api.dto.DefectLibraryInfo;
import com.sixbean.testpike.core.defects.api.dto.DefectRetestConclusionInput;
import com.sixbean.testpike.core.defects.api.dto.DefectRetestEntryView;
import com.sixbean.testpike.core.defects.api.dto.DefectRetestPlanLink;
import com.sixbean.testpike.core.defects.api.dto.DefectRetestView;
import com.sixbean.testpike.core.defects.api.dto.DefectTransitionInput;
import com.sixbean.testpike.core.defects.domain.service.DefectLibraryService;
import com.sixbean.testpike.core.defects.domain.service.DefectRetestService;
import com.sixbean.testpike.core.plans.api.dto.CaseScopeRule;
import com.sixbean.testpike.core.plans.api.dto.EntryCriteria;
import com.sixbean.testpike.core.plans.api.dto.ExitCriteria;
import com.sixbean.testpike.core.plans.api.dto.PlanCreateInput;
import com.sixbean.testpike.core.plans.api.dto.PlanInfo;
import com.sixbean.testpike.core.plans.api.dto.RehearsalDraftView;
import com.sixbean.testpike.core.plans.domain.component.RehearsalDraftComposer;
import com.sixbean.testpike.core.plans.domain.service.PlanService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Defect retest loop. The retest batch is an ordinary execution plan produced by
 * the shared rehearsal composer and the ordinary plan-create chain, so plan,
 * batch, execution and reporting faces keep working unchanged; this service only
 * records the lineage on the defect side and archives the conclusions.
 */
@Service
public class DefectRetestServiceImpl implements DefectRetestService {

    private static final int CONCLUSION_REPRODUCIBLE = 1;
    private static final int CONCLUSION_FIXED = 2;
    private static final int CONCLUSION_INCONCLUSIVE = 3;

    /** Timeline cap: newest first, older entries are trimmed (bounded growth). */
    static final int MAX_HISTORY = 50;

    private static final int DEFECT_CLOSED = 5;
    private static final int DEFECT_REOPENED = 6;
    private static final int MAX_TRANSITION_STEPS = 8;
    private static final int NOTE_MAX = 500;

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbcTemplate;
    private final DefectLibraryService defectLibraryService;
    private final PlanService planService;
    private final RehearsalDraftComposer rehearsalDraftComposer;
    private final ObjectMapper objectMapper;

    public DefectRetestServiceImpl(JdbcTemplate jdbcTemplate,
                                   DefectLibraryService defectLibraryService,
                                   PlanService planService,
                                   RehearsalDraftComposer rehearsalDraftComposer,
                                   ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.defectLibraryService = defectLibraryService;
        this.planService = planService;
        this.rehearsalDraftComposer = rehearsalDraftComposer;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    @Audit(objectType = "defect", action = "defect_retest_initiate", objectId = "#defectId")
    public DefectRetestView initiate(long operatorId, long defectId) {
        DefectLibraryInfo defect = defectLibraryService.get(defectId);
        if (defect.caseId() == null) {
            throw new ServiceException("缺陷未关联用例，无法发起复测——请在「缺陷库」打开该缺陷点「编辑」，" // no-cjk-keep: user-facing message
                    + "在「关联用例」选择要复测的用例后重新发起；没有对应用例时请先在「用例管理」补建并关联", // no-cjk-keep: user-facing message
                    BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("defect.retest.case_missing");
        }
        if (defect.status() == DEFECT_CLOSED) {
            throw new ServiceException("已关闭的缺陷不能发起复测——请先在「缺陷详情」点「流转」，" // no-cjk-keep: user-facing message
                    + "把「目标状态」选为「重新打开」并填写原因后再发起复测", // no-cjk-keep: user-facing message
                    BizErrorCode.STATE_MACHINE_REJECT)
                .withMessageKey("defect.retest.closed_locked");
        }
        Long inFlight = inFlightPlanId(defectId);
        if (inFlight != null) {
            return assembleView(defectLibraryService.get(defectId), true);
        }
        Long envId = defaultEnvId(defect.projectId());
        if (envId == null) {
            throw new ServiceException("项目暂无可用执行环境，无法发起复测——请先到「项目管理」打开本项目" // no-cjk-keep: user-facing message
                    + "的「环境配置」新增开发/测试环境（填写环境名称与访问地址）后重新发起复测", // no-cjk-keep: user-facing message
                    BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("defect.retest.env_missing");
        }
        RehearsalDraftView draft = rehearsalDraftComposer.composeForDefect(
                defect.projectId(), defect.caseId(), defect.title(), envId);
        PlanInfo plan = planService.create(operatorId, new PlanCreateInput(
                defect.projectId(), draft.planName(), null, null, draft.envIds(),
                CaseScopeRule.of(List.of(), List.of(), null, List.of(),
                        List.of(defect.caseId())),
                EntryCriteria.of(true), ExitCriteria.of(null, null),
                null, null, 1));
        jdbcTemplate.update("UPDATE tp_defect SET retest_plan_id = ?, version = version + 1,"
                + " updated_at = now() WHERE id = ?", plan.id(), defectId);
        return assembleView(defectLibraryService.get(defectId), false);
    }

    @Override
    @Transactional
    @Audit(objectType = "defect", action = "defect_retest_conclusion", objectId = "#defectId")
    public DefectRetestView recordConclusion(long operatorId, long defectId,
                                             DefectRetestConclusionInput input) {
        if (input == null || input.conclusion() < CONCLUSION_REPRODUCIBLE
                || input.conclusion() > CONCLUSION_INCONCLUSIVE) {
            throw new ServiceException("复测结论仅支持 1=仍可复现 / 2=已修复 / 3=无法确认——" // no-cjk-keep: user-facing message
                    + "请在「缺陷详情」的「复测结论」重新选择后再提交", // no-cjk-keep: user-facing message
                    BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("defect.retest.conclusion_invalid");
        }
        String reason = input.reason() == null ? "" : input.reason().trim();
        String evidence = input.evidence() == null ? "" : input.evidence().trim();
        if (reason.length() > NOTE_MAX) {
            throw new ServiceException("复测说明不能超过 500 个字符——请在「复测结论」弹窗的「说明」输入框" // no-cjk-keep: user-facing message
                    + "删减到 500 字以内后提交", BizErrorCode.VALIDATION_ERROR)  // no-cjk-keep: refusal text kept verbatim, line split only to chain the key
                .withMessageKey("defect.retest.reason_too_long");
        }
        if (evidence.length() > NOTE_MAX) {
            throw new ServiceException("证据说明不能超过 500 个字符——请在「复测结论」弹窗的「证据」输入框" // no-cjk-keep: user-facing message
                    + "删减到 500 字以内后提交", BizErrorCode.VALIDATION_ERROR)  // no-cjk-keep: refusal text kept verbatim, line split only to chain the key
                .withMessageKey("defect.retest.evidence_too_long");
        }
        DefectLibraryInfo defect = defectLibraryService.get(defectId);
        if (input.conclusion() == CONCLUSION_FIXED && reason.isEmpty()) {
            throw new ServiceException("结论选「已修复」必须填写说明——请在「复测结论」弹窗的「说明」输入框" // no-cjk-keep: user-facing message
                    + "写清验证通过的依据（如通过批次、验证人）后提交", // no-cjk-keep: user-facing message
                    BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("defect.retest.reason_required_fixed");
        }
        if (input.conclusion() == CONCLUSION_FIXED) {
            closeThroughStateMachine(operatorId, defect, input.version(), reason);
        }
        DefectRetestPlanLink link = planLink(defectId);
        List<DefectRetestEntryView> history = readHistory(defectId);
        history.add(0, new DefectRetestEntryView(input.conclusion(),
                link.planId(), link.planName(), reason.isEmpty() ? null : reason,
                evidence.isEmpty() ? null : evidence,
                operatorName(operatorId), LocalDateTime.now().format(TS)));
        while (history.size() > MAX_HISTORY) {
            history.remove(history.size() - 1);
        }
        jdbcTemplate.update("UPDATE tp_defect SET retest_history_json = ?, updated_at = now()"
                + " WHERE id = ?", writeHistory(history), defectId);
        return assembleView(defectLibraryService.get(defectId), false);
    }

    @Override
    public DefectRetestView view(long defectId) {
        DefectLibraryInfo defect = defectLibraryService.get(defectId);
        return assembleView(defect, false);
    }

    /**
     * Fixed conclusions move the defect to closed strictly through the defect
     * state machine: each hop is a legal transition of the single source, so an
     * unexpected state fails loudly instead of jumping status.
     */
    private void closeThroughStateMachine(long operatorId, DefectLibraryInfo defect,
                                          Integer version, String reason) {
        if (version == null || version <= 0) {
            throw new ServiceException("版本号不能为空——请关闭「复测结论」弹窗后重新打开缺陷详情，" // no-cjk-keep: user-facing message
                    + "加载最新数据后再提交结论", BizErrorCode.VALIDATION_ERROR)  // no-cjk-keep: refusal text kept verbatim, line split only to chain the key
                .withMessageKey("defect.retest.version_required");
        }
        if (defect.version() != version) {
            throw new ServiceException("缺陷已被他人修改——请关闭「复测结论」弹窗后重新打开缺陷详情，" // no-cjk-keep: user-facing message
                    + "加载最新版本再提交结论", BizErrorCode.VERSION_CONFLICT)  // no-cjk-keep: refusal text kept verbatim, line split only to chain the key
                .withMessageKey("defect.retest.revision_conflict");
        }
        DefectLibraryInfo current = defect;
        int steps = 0;
        while (current.status() != DEFECT_CLOSED) {
            int next = nextStepTowardClosed(current.status());
            if (next < 0 || ++steps > MAX_TRANSITION_STEPS) {
                throw new ServiceException("缺陷状态无法自动流转到「已关闭」（当前状态码 " + current.status() // no-cjk-keep: user-facing message
                        + "）——请在「缺陷详情」点「流转」手动把状态推进到「验证中」后再提交复测结论", // no-cjk-keep: user-facing message
                        BizErrorCode.STATE_MACHINE_REJECT)
                    .withMessageKey("defect.retest.close_path_blocked", current.status());
            }
            boolean lastHop = next == DEFECT_CLOSED;
            current = defectLibraryService.transition(operatorId, defect.id(),
                    new DefectTransitionInput(next, lastHop ? reason : null, current.version()));
        }
    }

    private int nextStepTowardClosed(int status) {
        return switch (status) {
            case 1, DEFECT_REOPENED -> 2;
            case 2 -> 3;
            case 3 -> 4;
            case 4 -> DEFECT_CLOSED;
            default -> -1;
        };
    }

    private Long inFlightPlanId(long defectId) {
        return jdbcTemplate.query("""
                SELECT p.id FROM tp_defect d
                JOIN tp_exec_plan p ON p.id = d.retest_plan_id
                WHERE d.id = ? AND p.status IN (1, 2, 3)
                """, rs -> rs.next() ? rs.getLong(1) : null, defectId);
    }

    private DefectRetestPlanLink planLink(long defectId) {
        return jdbcTemplate.query("""
                SELECT p.id, p.name, p.status FROM tp_defect d
                LEFT JOIN tp_exec_plan p ON p.id = d.retest_plan_id
                WHERE d.id = ?
                """, rs -> rs.next()
                        ? new DefectRetestPlanLink((Long) rs.getObject("id"), rs.getString("name"),
                                (Integer) rs.getObject("status"))
                        : new DefectRetestPlanLink(null, null, null), defectId);
    }

    private Long defaultEnvId(long projectId) {
        return jdbcTemplate.query("""
                SELECT id FROM tp_project_env WHERE project_id = ?
                ORDER BY (env_type = 1) DESC, env_type, id LIMIT 1
                """, rs -> rs.next() ? rs.getLong(1) : null, projectId);
    }

    private DefectRetestView assembleView(DefectLibraryInfo defect, boolean reused) {
        DefectRetestPlanLink link = planLink(defect.id());
        List<DefectRetestEntryView> history = readHistory(defect.id());
        String message;
        if (link.planId() == null) {
            message = "No retest batch yet; launch one to build a case-linked plan";
        } else if (reused) {
            message = "A retest batch is still in progress; it is reused instead of creating another";
        } else {
            message = "Retest batch is ready in the plan list; publish and start it there";
        }
        return new DefectRetestView(defect.id(), link.planId(), link.planName(),
                link.planStatus(), reused, history, message);
    }

    private List<DefectRetestEntryView> readHistory(long defectId) {
        String json = jdbcTemplate.query("SELECT retest_history_json FROM tp_defect WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, defectId);
        List<DefectRetestEntryView> history = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return history;
        }
        try {
            DefectRetestEntryView[] rows =
                    objectMapper.readValue(json, DefectRetestEntryView[].class);
            for (DefectRetestEntryView row : rows) {
                history.add(row);
            }
        } catch (Exception e) {
            throw new ServiceException("复测历史记录无法解析，请到「缺陷库」重新登记一条复测结论以重建时间线", // no-cjk-keep: user-facing message
                    BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("defect.retest.history_unreadable");
        }
        return history;
    }

    private String writeHistory(List<DefectRetestEntryView> history) {
        try {
            return objectMapper.writeValueAsString(history);
        } catch (Exception e) {
            throw new ServiceException("复测结论保存失败，请稍后重试；连续失败时请把当前说明复制备份后在「缺陷详情」页的复测结论栏再次提交", // no-cjk-keep: user-facing message
                    BizErrorCode.RESOURCE_CONFLICT)
                .withMessageKey("defect.retest.save_failed");
        }
    }

    private String operatorName(long operatorId) {
        return jdbcTemplate.query("SELECT display_name FROM tp_user WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, operatorId);
    }
}
