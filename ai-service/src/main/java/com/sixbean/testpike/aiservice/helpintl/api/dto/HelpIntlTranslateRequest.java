package com.sixbean.testpike.aiservice.helpintl.api.dto;

import java.util.List;

/**
 * One help-intl batch request. Two modes share this single door:
 * translation mode (authoring=false) carries the source chapters of one domain
 * to translate into a single target language; authoring mode (authoring=true)
 * carries no source chapters at all — the domain is missing every language,
 * so the service writes whole chapters in the requested language from the
 * supplied product material instead of translating an empty batch.
 * domainMaterial is an optional free-text digest of what is known server-side
 * about the domain (on-screen labels, menu anchors, page routes); it never
 * travels on the translation path.
 */
public record HelpIntlTranslateRequest(
        String domainCode,
        String targetLang,
        List<HelpIntlChapter> chapters,
        boolean authoring,
        String domainMaterial) {
}
