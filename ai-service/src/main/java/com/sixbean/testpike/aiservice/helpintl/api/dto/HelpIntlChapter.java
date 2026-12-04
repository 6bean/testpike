package com.sixbean.testpike.aiservice.helpintl.api.dto;

/**
 * One help chapter exchanged with the language-completion channel. sortNo keeps
 * the stored row identity (domain_code, sort_no, lang), so the caller can
 * persist the returned chapters without any position matching.
 */
public record HelpIntlChapter(Integer sortNo, String title, String bodyMd) {
}
