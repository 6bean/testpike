package com.sixbean.testpike.core.help.api.dto;

import java.util.List;

/**
 * Translated chapter set for one (domain, language) pair. The model field
 * records the resolved model id so the process ledger can attribute the
 * generation without a second call-log read.
 */
public record HelpIntlTranslateResponse(
        String domainCode,
        String targetLang,
        List<HelpIntlChapter> chapters,
        String model) {
}
