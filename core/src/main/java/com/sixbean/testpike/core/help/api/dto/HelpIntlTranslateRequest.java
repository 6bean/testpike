package com.sixbean.testpike.core.help.api.dto;

import java.util.List;

/**
 * Source chapters of one help domain (the authoritative Chinese corpus) to be
 * translated into a single target language by the ai-service orchestration.
 */
public record HelpIntlTranslateRequest(
        String domainCode,
        String targetLang,
        List<HelpIntlChapter> chapters) {
}
