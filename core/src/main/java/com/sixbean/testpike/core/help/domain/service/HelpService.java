package com.sixbean.testpike.core.help.domain.service;

import com.sixbean.testpike.core.help.api.dto.HelpDocInfo;

import java.util.List;


public interface HelpService {

    
    List<HelpDocInfo> list(String lang);

    
    List<HelpDocInfo> detail(String domainCode, String lang);

    /**
     * True when every Chinese chapter of the domain (matched by sort_no) already
     * has a chapter in the target language, so the completion channel can reuse
     * the stored corpus with zero re-translation. A blank target resolves to the
     * Chinese corpus; a domain without any Chinese chapters is vacuously covered
     * and must be detected separately via {@link #hasAnyChapter(String)}.
     */
    boolean hasCoverage(String domainCode, String lang);

    /**
     * True when the domain holds at least one chapter row in any language.
     * A negative answer marks the both-languages-missing shape where an AI
     * whole-chapter generation (flagged for review) applies.
     */
    boolean hasAnyChapter(String domainCode);

    /**
     * Upserts generated chapters for one (domain, language) pair on the
     * (domain_code, sort_no, lang) key. Rows whose title and body are unchanged
     * are not rewritten (no timestamp churn on identical replays); content
     * differences update the row in place. Returns the number of logical
     * chapters persisted for the request.
     */
    int persistGeneratedChapters(String domainCode, String lang, List<HelpDocInfo> chapters,
                                 String translationSource, String reviewStatus);

    String refreshVersion(String version);
}
