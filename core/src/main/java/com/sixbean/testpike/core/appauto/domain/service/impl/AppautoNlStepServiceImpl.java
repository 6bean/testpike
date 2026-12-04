package com.sixbean.testpike.core.appauto.domain.service.impl;

import com.sixbean.testpike.common.pipeline.DenialGuidanceFrame;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineInfo;
import com.sixbean.testpike.core.appauto.api.dto.AppautoNlStepLlmRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoNlStepRequest;
import com.sixbean.testpike.core.appauto.api.dto.AppautoNlStepView;
import com.sixbean.testpike.core.appauto.domain.component.AppautoConfigReader;
import com.sixbean.testpike.core.appauto.domain.component.AppautoIrStepGate;
import com.sixbean.testpike.core.appauto.domain.service.AppautoEngineService;
import com.sixbean.testpike.core.appauto.domain.service.AppautoNlStepService;
import com.sixbean.testpike.core.appauto.infrastructure.remote.client.AiServiceNlStepClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;


@Service
public class AppautoNlStepServiceImpl implements AppautoNlStepService {

    private final AppautoConfigReader configReader;
    private final AppautoEngineService engineService;
    private final AiServiceNlStepClient nlStepClient;
    private final AppautoIrStepGate stepGate;

    public AppautoNlStepServiceImpl(AppautoConfigReader configReader,
                                    AppautoEngineService engineService,
                                    AiServiceNlStepClient nlStepClient,
                                    AppautoIrStepGate stepGate) {
        this.configReader = configReader;
        this.engineService = engineService;
        this.nlStepClient = nlStepClient;
        this.stepGate = stepGate;
    }

    @Override
    public AppautoNlStepView generate(AppautoNlStepRequest request) {
        if (!configReader.nlStepEnabled()) {
            throw new ServiceException(DenialGuidanceFrame.switchClosedFeature("appauto.nlStep",
                    AppautoConfigReader.KEY_NL_STEP), BizErrorCode.FORBIDDEN);
        }
        if (request.description() == null || request.description().isBlank()) {
            throw new ServiceException("Write one Chinese sentence describing the operation first"
                    + " (for example: tap the login button and type the user name admin) - enter the"
                    + " description in the App step area (Description field) and press Generate again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.nlstep.err.descriptionRequired");
        }
        if (request.engineCode() == null || request.engineCode().isBlank()) {
            throw new ServiceException("Select the target engine in the App step area before"
                    + " generating - engines support different action sets and trimming the range"
                    + " needs that basis; pick the engine in the step editor (Execution engine"
                    + " field) and check the support surface each engine declares under Machine"
                    + " fleet -> Engine center",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.nlstep.err.engineRequired");
        }
        String engineCode = request.engineCode().trim().toUpperCase(Locale.ROOT);
        AppautoEngineInfo engine = engineService.getByCode(engineCode);
        if (engine.status() != 1) {
            throw new ServiceException("Engine " + engine.name() + " (" + engine.code()
                    + ") is retired and cannot be the generation target - pick an engine that is"
                    + " still listed in the catalog (Engine center)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.nlstep.err.engineOffline", engine.name(), engine.code());
        }
        List<String> allowedVerbs = stepGate.allowedVerbs(engine);
        if (allowedVerbs.isEmpty()) {
            throw new ServiceException("Engine " + engine.name() + " capability bitmap registers no"
                    + " IR baseline verb, so the generation range cannot be trimmed - check the"
                    + " capability flags of that engine (Engine center) for baseline actions such"
                    + " as tap, swipe or input and retry",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.nlstep.err.engineVerbsMissing", engine.name());
        }
        AppautoNlStepView answer = nlStepClient.generate(new AppautoNlStepLlmRequest(
                request.projectId(), engineCode, request.description().trim(), allowedVerbs));
        List<Map<String, Object>> steps = answer == null ? List.of() : answer.steps();
        if (steps == null || steps.isEmpty()) {
            throw new ServiceException("The model returned no steps (empty answer) - make the"
                    + " description more specific (action plus object, for example: open the home"
                    + " page, tap the search box, type the keyword) or press Generate again in the"
                    + " step area later",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.nlstep.err.emptyAnswer");
        }
        for (int i = 0; i < steps.size(); i++) {
            stepGate.checkStep(steps.get(i), allowedVerbs, i + 1);
        }
        return new AppautoNlStepView(steps);
    }
}
