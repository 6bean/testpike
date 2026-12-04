package com.sixbean.testpike.admin.repair.infrastructure.remote.client;

import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.repair.api.dto.ScriptRepairEventView;
import com.sixbean.testpike.admin.repair.api.dto.ScriptRepairView;

import java.util.List;


public interface ScriptRepairClient {

    
    PageView<ScriptRepairView> list(Long projectId, Long caseId, int page, int size);

    /** Books the operator's answer to the repair question card and resumes the round. */
    Boolean answer(Long caseId, String answer);

    /** Question-card window of one case's repair face (read-only, newest run). */
    List<ScriptRepairEventView> processEvents(Long caseId, long cursor, Integer limit);
}
