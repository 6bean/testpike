package com.sixbean.testpike.core.llmconfig.domain.service;

import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigBrief;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigInfo;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigInput;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigProjection;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmProbeDraftInput;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmProbeReceipt;
import com.sixbean.testpike.core.llmconfig.api.dto.ProjectLlmConfigInfo;

import java.util.List;


public interface LlmConfigService {

 
    List<LlmConfigInfo> list(Integer modelType);

    
    default List<LlmConfigInfo> list() {
        return list(null);
    }

    
    LlmConfigInfo get(long id);

    /**
     * Credential-free projection of one row for the dialog pass-through door. Throws NOT_FOUND
     * with a page-level direction when the id binds nothing (dangling reference surfaced, R63).
     */
    LlmConfigProjection projection(long id);

    
    LlmConfigInfo create(Long operatorId, LlmConfigInput input);

    
    LlmConfigInfo update(Long operatorId, long id, LlmConfigInput input);

    
    void delete(long id);

 
    ProjectLlmConfigInfo getProjectConfig(long projectId);

 
    ProjectLlmConfigInfo updateProjectConfig(Long operatorId, long projectId, Long llmConfigId);

 
    LlmConfigBrief resolveProjectBrief(long projectId);

    
    LlmConfigBrief resolveProjectEmbeddingBrief(long projectId);

    
    List<LlmConfigBrief> listEnabledBriefs();

    
    List<LlmConfigBrief> listEnabledBriefs(Integer modelType);

    /**
     * Trial-run a draft config against its provider without saving anything
     * (draft-config trial run): edit-mode blank keys backfill from the stored
     * ciphertext, create-mode blank keys are refused with a fix path, the
     * per-operator minute budget is enforced, and the event lands in the
     * audit ledger.
     */
    LlmProbeReceipt probeDraft(Long operatorId, LlmProbeDraftInput draft);
}
