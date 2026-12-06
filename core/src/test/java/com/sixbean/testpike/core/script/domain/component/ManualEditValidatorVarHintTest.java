package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.ActionJsonValidator;
import com.sixbean.testpike.common.util.MissingKeyCandidates;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The manual-edit save gate reads the hot candidate cap (same carrier the
 * runtime variable gate uses) and renders the hint in the request locale, so a
 * deployed instance can silence candidate lists without touching code.
 */
class ManualEditValidatorVarHintTest {

    @AfterEach
    void restoreLocale() {
        // Clear the BINDING as well as the default: a residual bound locale
        // (left by an earlier class on the shared surefire thread) outranks
        // any default and was the CI-only hint-language defect.
        org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        org.springframework.context.i18n.LocaleContextHolder.setDefaultLocale(null);
    }

    private String envelope() {
        return "{\"version\":\"v2\",\"caseId\":\"c1\",\"env\":\"dev\","
                + "\"setup\":[{\"action\":\"wait\",\"saveAs\":\"username\"}],"
                + "\"steps\":[{\"action\":\"input\",\"target\":{\"name\":\"u\"},"
                + "\"value\":\"{{VAR:usernme}}\"}]}";
    }

    private String refusalReason(ConfigCacheHolder holder) {
        ManualEditValidator validator = new ManualEditValidator(
                new ActionJsonValidator(), new StepAliasLookupStub(), holder);
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> validator.check(7L, ManualEditValidator.GENERATED_BY_MANUAL, envelope()));
        return String.valueOf(refusal.getParams()[0]);
    }

    @Test
    void saveGateAppendsCandidateHintUnderDefaultCap() {
        // Bind the track on THIS thread (not only the default): a leaked
        // binding from another class would otherwise beat setDefaultLocale.
        org.springframework.context.i18n.LocaleContextHolder
                .setLocale(Locale.SIMPLIFIED_CHINESE);
        org.springframework.context.i18n.LocaleContextHolder
                .setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        String reasons = refusalReason(new ConfigCacheHolder());
        assertTrue(reasons.contains("最接近的已有键：username"), reasons);
        assertTrue(reasons.contains("配置入口：用例管理 → 步骤 → 保存为变量"), reasons);
    }

    @Test
    void hotKeyZeroSilencesCandidatesButKeepsEntryPath() {
        org.springframework.context.i18n.LocaleContextHolder
                .setLocale(Locale.SIMPLIFIED_CHINESE);
        org.springframework.context.i18n.LocaleContextHolder
                .setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        ConfigCacheHolder holder = new ConfigCacheHolder();
        holder.put(MissingKeyCandidates.CONFIG_KEY_LIMIT, "0");
        String reasons = refusalReason(holder);
        assertFalse(reasons.contains("最接近的已有键"), reasons);
        assertTrue(reasons.contains("配置入口：用例管理"), reasons);
    }
}
