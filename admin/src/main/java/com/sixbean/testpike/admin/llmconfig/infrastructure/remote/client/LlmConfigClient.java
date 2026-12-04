package com.sixbean.testpike.admin.llmconfig.infrastructure.remote.client;

import com.sixbean.testpike.admin.llmconfig.api.dto.GoldenDriftPageView;
import com.sixbean.testpike.admin.llmconfig.api.dto.GoldenPackBuildInput;
import com.sixbean.testpike.admin.llmconfig.api.dto.GoldenPackPageView;
import com.sixbean.testpike.admin.llmconfig.api.dto.GoldenPackSummary;
import com.sixbean.testpike.admin.llmconfig.api.dto.LlmConfigSaveRequest;
import com.sixbean.testpike.admin.llmconfig.api.dto.LlmConfigView;
import com.sixbean.testpike.admin.llmconfig.api.dto.LlmProbeDraftRequest;
import com.sixbean.testpike.admin.llmconfig.api.dto.LlmProbeReceiptView;

import java.util.List;


public interface LlmConfigClient {

 
    List<LlmConfigView> list(Integer modelType);

    
    default List<LlmConfigView> list() {
        return list(null);
    }

    LlmConfigView get(long id);

    LlmConfigView create(LlmConfigSaveRequest request);

    LlmConfigView update(long id, LlmConfigSaveRequest request);

    void delete(long id);

    /**
     * Trial-run a draft config without saving it (draft-config trial run).
     * The blank-key backfill, refusal wording and per-minute guardrail all
     * live in core; this bridge only forwards the operator identity.
     */
    LlmProbeReceiptView probe(LlmProbeDraftRequest request);

    
    ProjectLlmConfigRef getProjectConfig(long projectId);

    
    ProjectLlmConfigRef updateProjectConfig(long projectId, Long llmConfigId);

    
    List<LlmConfigView> listEnabled();

    /**
 * Paged route-axis golden replay ledger : newest-first switch
 * replays; all three filters optional so the page can pull one family, one
 * switch side, or the whole ledger through the same read.
 */
    GoldenDriftPageView routeReplays(String domain, String controlRef, String candidateRef,
                                     int page, int pageSize);

    /**
 * Pins the project's live in-scope entries as the next golden pack version
 * (append-only rebuild). A project without gold is refused by core with the
 * entry path stated, never recorded as an empty pack.
 */
    GoldenPackSummary buildPack(GoldenPackBuildInput input);

    /** Newest version of one named pack (NULL data = never built). */
    GoldenPackSummary latestPack(long projectId, String packName);

    /** Bounded pack listing per project, newest-version-first inside each family. */
    GoldenPackPageView packsPage(long projectId, String packName, int page, int pageSize);
}
