package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.ScriptSourceContract;
import com.sixbean.testpike.common.util.ScriptStyleContract;
import com.sixbean.testpike.common.util.ScriptStyleViolation;
import org.springframework.stereotype.Component;

import java.util.List;


@Component
public class ScriptStyleGate {

    /**
     * Unconditional after the R87-C retirement of the old enable switch: an off
     * state let generated scripts break the shared style contract, forcing every
     * downstream reader to guess. Only codegen-source scripts are audited;
     * manual and imported sources keep the legacy pass-through.
     */
    public void check(int generatedBy, String actionJson) {
        if (generatedBy != ScriptSourceContract.GENERATED_BY_CODEGEN) {
            return;
        }
        List<ScriptStyleViolation> violations = ScriptStyleContract.check(actionJson);
        if (!violations.isEmpty()) {
            String detail = ScriptStyleContract.describe(violations);
            throw new ServiceException("脚本未通过团队规范闸：" // no-cjk-keep: legacy refusal sentence kept verbatim for existing consumers
                    + detail
                    + "——请在脚本编辑页按上述条目逐步修正后重新保存", // no-cjk-keep: legacy refusal sentence tail kept verbatim
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("script.style.violations", detail); // no-cjk-keep: legacy refusal sentence kept verbatim; the locale sentence renders from the attached key
        }
    }
}
