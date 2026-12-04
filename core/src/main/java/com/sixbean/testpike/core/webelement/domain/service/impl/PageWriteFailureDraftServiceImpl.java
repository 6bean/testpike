package com.sixbean.testpike.core.webelement.domain.service.impl;

import com.sixbean.testpike.core.webelement.domain.component.PageWriteDraftRefusals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.webelement.PageWriteProfileView;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.service.SystemDraftService;
import com.sixbean.testpike.core.webelement.domain.component.CaseDraftPayloadAssembler;
import com.sixbean.testpike.core.webelement.domain.service.PageWriteFailureDraftService;
import com.sixbean.testpike.core.webelement.domain.service.PageWriteProfileQueryService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Files a pending case draft from one booked network failure .
 * <p>Every guard answers in three parts (R63): what the offending value is,
 * what range/existence the caller passed, and where to retry from. Reads go
 * through the shared query door so the project segment rule lives in exactly
 * one place; the payload itself is assembled by
 * {@link CaseDraftPayloadAssembler}, the single shape both failure doors
 * speak. Nothing here writes a case — the card lands only after a human
 * confirms it through the generic door.
 */
@Service
public class PageWriteFailureDraftServiceImpl implements PageWriteFailureDraftService {

    /** Network-attribution dialect: 3 = environment (reset/timeout), else product defect. */
    private static final int ERROR_TYPE_ENVIRONMENT = 3;

    /** Draft text names the door that observed the failure. */
    private static final String ORIGIN = "整站探测"; // no-cjk-keep: draft card origin phrase is business content a reviewer reads

    private final PageWriteProfileQueryService profiles;
    private final SystemDraftService draftService;
    private final CaseDraftPayloadAssembler assembler;

    public PageWriteFailureDraftServiceImpl(PageWriteProfileQueryService profiles,
                                            SystemDraftService draftService,
                                            CaseDraftPayloadAssembler assembler) {
        this.profiles = profiles;
        this.draftService = draftService;
        this.assembler = assembler;
    }

    @Override
    public long toCaseDraft(Long projectId, long profileId, int failureIndex) {
        if (projectId == null) {
            throw PageWriteDraftRefusals.projectMissing();
        }
        PageWriteProfileView row = profiles.findByIdInProject(projectId, profileId);
        if (row == null) {
            throw PageWriteDraftRefusals.profileNotFound(profileId);
        }
        List<JsonNode> failures = row.netFailures();
        if (failures.isEmpty()) {
            throw PageWriteDraftRefusals.noFailures(profileId);
        }
        if (failureIndex < 0 || failureIndex >= failures.size()) {
            throw PageWriteDraftRefusals.failureIndexOutOfRange(failureIndex, failures.size());
        }
        CaseDraftPayloadAssembler.FailureFact fact = fact(row, failures.get(failureIndex));
        ObjectNode payload = assembler.payload(fact);
        return draftService.postStructuredDraft(projectId, DraftObjectType.CASE_WRITE.wireName,
                CaseDraftPayloadAssembler.summary(fact), payload.toString(), null);
    }

    private CaseDraftPayloadAssembler.FailureFact fact(PageWriteProfileView row, JsonNode failure) {
        return new CaseDraftPayloadAssembler.FailureFact(ORIGIN,
                text(failure, "method", "REQUEST"), text(failure, "url", ""), row.pageUrl(),
                causeOf(failure), failure.path("errorType").asInt(1) == ERROR_TYPE_ENVIRONMENT);
    }

    /** HTTP status when one was booked, otherwise the request-failure reason text. */
    private static String causeOf(JsonNode failure) {
        JsonNode status = failure.get("status");
        if (status != null && !status.isNull()) {
            return "HTTP " + status.asInt();
        }
        return text(failure, "failureText", "连接中断");
    }

    private static String text(JsonNode node, String field, String fallback) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? fallback : value.asText(fallback);
    }
}
