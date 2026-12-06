package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.ActionCheckResult;
import com.sixbean.testpike.common.util.ActionJsonValidator;
import com.sixbean.testpike.common.util.MissingKeyCandidates;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.config.domain.component.IntegerConfigReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;


@Component
public class ManualEditValidator {

    private static final Logger log = LoggerFactory.getLogger(ManualEditValidator.class);

    private final ActionJsonValidator actionJsonValidator;
    private final com.sixbean.testpike.core.apitest.domain.service.StepAliasService stepAliasService;
    private final ConfigCacheHolder configCacheHolder;

    public ManualEditValidator(ActionJsonValidator actionJsonValidator,
                               com.sixbean.testpike.core.apitest.domain.service.StepAliasService stepAliasService,
                               ConfigCacheHolder configCacheHolder) {
        this.actionJsonValidator = actionJsonValidator;
        this.stepAliasService = stepAliasService;
        this.configCacheHolder = configCacheHolder;
    }

    
    public void check(long projectId, int generatedBy, String actionJson) {
        if (generatedBy != GENERATED_BY_MANUAL) {
            return;
        }
        // Hot candidate cap + request locale, same carriers as the runtime
        // template-variable gate; cap 0 silences the list, never the refusal.
        int cap = Math.min(IntegerConfigReader.read(configCacheHolder, log,
                        MissingKeyCandidates.CONFIG_KEY_LIMIT,
                        MissingKeyCandidates.DEFAULT_LIMIT),
                MissingKeyCandidates.MAX_LIMIT_CEILING);
        String locale = MissingKeyCandidates.localeFrom(LocaleContextHolder.getLocale().toString());
        ActionCheckResult result = actionJsonValidator.validate(
                actionJson, stepAliasService.aliasNames(projectId), cap, locale);
        if (!result.passed()) {
            String reasons = String.join("；", result.errors()); // no-cjk-keep: the locale dictionary keeps the same separator so the sentence reads the same after rendering
            throw new ServiceException("脚本内容校验未通过：" + reasons // no-cjk-keep: legacy refusal sentence kept verbatim; the locale sentence renders from the attached key
                            + "——请在脚本编辑页按上述原因修正对应步骤的「动作 JSON」后重新保存",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("script.manual.invalid", reasons); // no-cjk-keep: legacy refusal sentence kept verbatim; the locale sentence renders from the attached key
        }
    }

    
    public static final int GENERATED_BY_MANUAL =
            com.sixbean.testpike.common.util.ScriptSourceContract.GENERATED_BY_MANUAL;
}
