package com.sixbean.testpike.core.tags.domain.service;

import com.sixbean.testpike.core.tags.api.dto.TagCreateInput;
import com.sixbean.testpike.core.tags.api.dto.TagInfo;
import com.sixbean.testpike.core.tags.api.dto.TagLinkInput;
import com.sixbean.testpike.core.tags.api.dto.TagMergeInput;
import com.sixbean.testpike.core.tags.api.dto.TagRenameInput;
import com.sixbean.testpike.core.tags.api.dto.TagStats;

import java.util.List;
import java.util.Map;


public interface TagService {

    
    TagInfo create(Long operatorId, TagCreateInput input);

    
    TagInfo rename(Long operatorId, long tagId, TagRenameInput input);

    
    void merge(Long operatorId, TagMergeInput input);

 
    void delete(Long operatorId, long tagId);

    
    List<TagInfo> list(long projectId);

    /**
     * Sorted tag list (table-feature baseline: ORDER BY happens in SQL through
     * a physical-column whitelist, never in the browser over one pageful).
     *
     * @param sortBy  whitelist key (name/type/created_at/case_count);
     *                null/blank keeps the historical id-ASC default;
     *                off-whitelist key fails closed with a human 400
     * @param sortDir asc = ascending, anything else = descending
     */
    List<TagInfo> list(long projectId, String sortBy, String sortDir);

    
    List<TagInfo> listVisible(List<Long> projectIds);

    
    TagInfo get(long tagId);

    /**
 * Raw optimistic version of a tag-dictionary row (AM batch
 * the dialog door re-anchors rename/merge proposals onto the live value).
 * Returns null when the row is gone — the caller skips the anchor honestly.
 */
    Integer currentVersion(long tagId);

    
    List<TagStats> stats(long projectId);

    
    List<TagStats> statsVisible(List<Long> projectIds);

 
    List<TagInfo> setCaseTags(Long operatorId, long caseId, TagLinkInput input);

    /**
     * Compliance framework entries shipped in the system bucket. Read-only:
     * the registry resource owns the set, callers never create or edit them.
     */
    List<TagInfo> listCompliance();

    /**
     * Replaces the tags pinned on a requirement point. Accepted entries are the
     * requirement's own project tags plus the shipped compliance entries; a tag
     * from another project is refused.
     */
    List<TagInfo> setRequirementTags(Long operatorId, long requirementId, TagLinkInput input);

    List<TagInfo> requirementTags(long requirementId);

    /**
     * Replaces the tags pinned on one evaluation set version. The set has no
     * entity row of its own, so the caller supplies the owning project.
     */
    List<TagInfo> setEvaluationSetTags(Long operatorId, String setName, Integer setVersion,
            TagLinkInput input);

    List<TagInfo> evaluationSetTags(String setName, Integer setVersion, long projectId);

    
    List<TagInfo> caseTags(long caseId);

    
    Map<Long, List<TagInfo>> tagsByCases(long projectId, List<Long> caseIds);
}
