package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoRecordDraftInput;
import com.sixbean.testpike.core.appauto.api.dto.AppautoRecordDraftStepInput;
import com.sixbean.testpike.core.appauto.api.dto.AppautoRecordFlowLlmRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoRecordFlowRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoRecordFlowView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.component.AppautoIrStepGate;
import com.sixbean.testpike.core.appauto.domain.service.AppautoEngineService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoRecordDraftService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoRecordFlowService;
import com.sixbean.testpike.core.appauto.infrastructure.remote.client.AiServiceRecordFlowClient;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import com.sixbean.testpike.core.executor.domain.service.ExecTaskService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;


@Service
public class AppautoRecordFlowServiceImpl implements AppautoRecordFlowService {

    private final AppautoConfigReader configReader;
    private final AppautoEngineService engineService;
    private final ExecTaskService execTaskService;
    private final AiServiceRecordFlowClient recordFlowClient;
    private final AppautoRecordDraftService draftService;
    private final AppautoIrStepGate stepGate;
    private final ObjectMapper objectMapper;

    public AppautoRecordFlowServiceImpl(AppautoConfigReader configReader,
                                        AppautoEngineService engineService,
                                        ExecTaskService execTaskService,
                                        AiServiceRecordFlowClient recordFlowClient,
                                        AppautoRecordDraftService draftService,
                                        AppautoIrStepGate stepGate,
                                        ObjectMapper objectMapper) {
        this.configReader = configReader;
        this.engineService = engineService;
        this.execTaskService = execTaskService;
        this.recordFlowClient = recordFlowClient;
        this.draftService = draftService;
        this.stepGate = stepGate;
        this.objectMapper = objectMapper;
    }

    @Override
    public AppautoRecordFlowView generate(AppautoRecordFlowRequest request) {
        if (!configReader.recordToFlowEnabled()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.recordToFlow",
                    AppautoConfigReader.KEY_RECORD_TO_FLOW), BizErrorCode.FORBIDDEN);
        }
        if (request == null || request.taskId() == null) {
            throw new ServiceException("The record-to-flow run is missing its source task id (the"
                    + " owning project is resolved from the task row) - start the run from the"
                    + " \"Record to flow\" panel so the recording session supplies it",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.record.flow.err.taskRequired");
        }
        if (request.engineCode() == null || request.engineCode().isBlank()) {
            throw new ServiceException("The record-to-flow run is missing its target engine - engines"
                    + " differ in the actions they accept and the draft must be trimmed against one -"
                    + " select a target engine on the \"Record to flow\" panel and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.record.flow.err.engineRequired");
        }
        String eventSource = request.eventSource() == null ? ""
                : request.eventSource().trim().toLowerCase(Locale.ROOT);
        if (!AppautoRecordDraftService.EVENT_SOURCES.contains(eventSource)) {
            throw new ServiceException("The record-to-flow run is missing its capture mode (native"
                    + " engine event stream or scrcpy Android fallback input injection) - the mode is"
                    + " decided by the executor recording layer, so check the modes that engine"
                    + " supports on the engine center page and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.record.flow.err.captureModeRequired");
        }
        if (request.events() == null || request.events().isEmpty()) {
            throw new ServiceException("The record-to-flow run is missing its event sequence (no model"
                    + " calls are made without recorded material) - finish a recording session first,"
                    + " then start the run from the \"Record to flow\" panel",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.record.flow.err.eventsRequired");
        }
        String engineCode = request.engineCode().trim().toUpperCase(Locale.ROOT);
        AppautoEngineInfo engine = engineService.getByCode(engineCode);
        if (engine.status() != 1) {
            throw new ServiceException("Engine \"" + engine.name() + "\" (" + engine.code()
                    + ") is offline, so it cannot be a record-to-flow target - switch to an engine"
                    + " that is still listed on the engine center page and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.record.flow.err.engineOffline",
                            engine.name(), engine.code());
        }
        List<String> allowedVerbs = stepGate.allowedVerbs(engine);
        if (allowedVerbs.isEmpty()) {
            throw new ServiceException("Engine \"" + engine.name() + "\" has no IR baseline verb"
                    + " registered in its capability bitmap, so the draft range cannot be trimmed -"
                    + " check that engine's capability bitmap on the engine center page and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.record.flow.err.engineVerbsMissing", engine.name());
        }
        ExecTaskInfo task = execTaskService.get(request.taskId());

        List<Map<String, Object>> steps = recordFlowClient.generate(
                new AppautoRecordFlowLlmRequest(task.projectId(), engineCode, eventSource,
                        request.events(), allowedVerbs));
        if (steps == null || steps.isEmpty()) {
            throw new ServiceException("The model answered with no steps (empty answer) - check that"
                    + " the recorded event sequence on the \"Record to flow\" panel covers real"
                    + " operations, or retry later",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.record.flow.err.emptyAnswer");
        }
        List<AppautoRecordDraftStepInput> draftSteps = new ArrayList<>(steps.size());
        for (int i = 0; i < steps.size(); i++) {
            draftSteps.add(toDraftStep(steps.get(i), allowedVerbs, i + 1));
        }
        long draftId = draftService.record(new AppautoRecordDraftInput(
                task.id(), eventSource, request.title(), draftSteps));
        return new AppautoRecordFlowView(draftId, draftSteps.size());
    }

    private AppautoRecordDraftStepInput toDraftStep(Map<String, Object> step,
                                                    List<String> allowedVerbs, int stepNo) {
        stepGate.checkStep(step, allowedVerbs, stepNo);
        Object rawTarget = step.get("target");
        String target;
        if (rawTarget == null) {
            target = "{}";
        } else if (rawTarget instanceof Map<?, ?> locator) {
            try {
                target = objectMapper.writeValueAsString(locator);
            } catch (Exception e) {
                throw new ServiceException("Step " + stepNo + " of the model answer has a locator"
                        + " object that cannot be serialized (" + e.getMessage()
                        + "), so this run stored no draft - retry on the \"Record to flow\" panel;"
                        + " if it keeps happening, simplify the locator of that step",
                        BizErrorCode.VALIDATION_ERROR)
                        .withMessageKey("appauto.record.flow.err.locatorSerializeFailed",
                                stepNo, e.getMessage());
            }
        } else {
            throw new ServiceException("Step " + stepNo + " of the model answer has a locator"
                    + " strategy that is not a locator object (current=" + rawTarget + ") - a draft"
                    + " step needs an object form (example: {\"resourceId\":\"...\"}), so this run"
                    + " was rejected as a whole - please retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.record.flow.err.locatorNotObject",
                            stepNo, rawTarget);
        }
        Object value = step.get("value");
        Object reason = step.get("reason");
        return new AppautoRecordDraftStepInput(stepNo, String.valueOf(step.get("action")),
                target, value == null ? null : String.valueOf(value),
                reason == null ? null : String.valueOf(reason));
    }
}
