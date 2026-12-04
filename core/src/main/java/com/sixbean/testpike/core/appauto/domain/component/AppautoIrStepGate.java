package com.sixbean.testpike.core.appauto.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.UiActionContract;
import com.sixbean.testpike.core.appauto.api.dto.AppautoEngineInfo;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;


@Component
public class AppautoIrStepGate {

    
    private static final int APP_PREFIX_LEN = UiActionContract.APP_NAMESPACE.length();

    
    public List<String> allowedVerbs(AppautoEngineInfo engine) {
        return UiActionContract.prunedVerbs(engine.capabilities());
    }

    
    public void checkStep(Map<String, Object> step, List<String> allowedVerbs, int stepNo) {
        Object action = step == null ? null : step.get("action");
        if (action == null || String.valueOf(action).isBlank()) {
            throw new ServiceException("Model answer step " + stepNo + " has no action name (the action field)"
                    + " - the step shape is incomplete; retry, or make the description more specific"
                    + " (a valid example: open the login page and tap the login button)",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.irStep.err.actionMissing", stepNo);
        }
        String actionName = String.valueOf(action);
        if (!UiActionContract.isAppAction(actionName)) {
            throw new ServiceException("Model answer step " + stepNo + " uses \"" + actionName
                    + "\", which is not an app-prefixed abstract action - natural-language steps produce"
                    + " only app.* IR actions (that is what lets a case switch engines unchanged); retry,"
                    + " or rewrite the step in the Case Detail page using an app-prefixed action such as app.launch",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.irStep.err.actionNotApp", stepNo, actionName);
        }
        String violation = UiActionContract.appActionViolation(actionName);
        if (violation != null) {
            throw new ServiceException("Model answer step " + stepNo + " was refused: " + actionName
                    + " is not in the abstract action IR baseline - engine-agnostic actions cover only the "
                    + UiActionContract.IR_VERBS.size() + " baseline verbs: "
                    + String.join(" / ", UiActionContract.IR_VERBS)
                    + " (that baseline is what lets a case switch engines unchanged; platform-specific"
                    + " abilities belong in the engine descriptor capability flags, not in new verbs)"
                    + " - rewrite that step description accordingly and retry; for natural-language steps"
                    + " you can generate again in the Case Detail page",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.irStep.err.actionViolated", stepNo, actionName,
                            UiActionContract.IR_VERBS.size(), String.join(" / ", UiActionContract.IR_VERBS));
        }
        Set<String> allowed = allowedVerbs.stream().collect(Collectors.toSet());
        String verb = actionName.substring(APP_PREFIX_LEN);
        if (!allowed.contains(verb)) {
            throw new ServiceException("Model answer step " + stepNo + " uses \"" + actionName
                    + "\", which is outside the target engine capability bitmap (that engine does not"
                    + " support this action) - the whole generation was refused; pick an engine that"
                    + " supports it in the Engine Center page, or rewrite the description",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("appauto.irStep.err.actionUnsupported", stepNo, actionName);
        }
    }
}
