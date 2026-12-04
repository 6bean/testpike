package com.sixbean.testpike.core.document.api.dto;

import com.sixbean.testpike.core.requirement.api.dto.RequirementAnchorSource;

import java.util.List;

public record ExtractionItem(long id, String title, String acceptanceCriteria,
                             String chapter, Double confidence,
                             boolean selected, Long requirementId,
                             String evidence, Long chunkId,
                             List<RequirementAnchorSource> anchorSources,
                             List<String> ambiguity,
                             List<ExtractionConflictCard> conflict) {

    /** Pre-consistency preview form: single-document rows never grow the
     *  ambiguity/conflict channels, so legacy previews keep their exact shape
     *  and rows stored before the channels existed read back with null keys. */
    public ExtractionItem(long id, String title, String acceptanceCriteria,
                          String chapter, Double confidence,
                          boolean selected, Long requirementId,
                          String evidence, Long chunkId,
                          List<RequirementAnchorSource> anchorSources) {
        this(id, title, acceptanceCriteria, chapter, confidence, selected, requirementId,
                evidence, chunkId, anchorSources, null, null);
    }

    /** Pre-joint preview form: single-source items never grow the
     *  anchorSources channel, so legacy previews keep their exact shape. */
    public ExtractionItem(long id, String title, String acceptanceCriteria,
                          String chapter, Double confidence,
                          boolean selected, Long requirementId,
                          String evidence, Long chunkId) {
        this(id, title, acceptanceCriteria, chapter, confidence, selected, requirementId,
                evidence, chunkId, null);
    }

    public ExtractionItem(long id, String title, String acceptanceCriteria,
                          String chapter, Double confidence,
                          boolean selected, Long requirementId) {
        this(id, title, acceptanceCriteria, chapter, confidence, selected, requirementId,
                null, null, null);
    }
}
