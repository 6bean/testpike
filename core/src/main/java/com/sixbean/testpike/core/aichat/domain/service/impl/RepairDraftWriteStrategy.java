package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.service.DraftWriteStrategy;
import com.sixbean.testpike.core.script.api.dto.ScriptInfo;
import com.sixbean.testpike.core.script.domain.service.ScriptService;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Script-repair landing strategy behind the generic draft door (AO batch
 * stage 1; the write half of the repair chain, moved verbatim so
 * behaviour and refusal wording spectrum stay identical for the repair card).
 * <p>Owns the kind-specific optimistic anchor: the proposal was cut against
 * tp_script.version = base_version, so the live version must still match
 * before {@code saveRepaired} lands one new version. A mismatch (40901)
 * writes nothing; the confirmation chain burns the ticket either way —
 * stale proposals need a fresh human confirmation, never a blind retry.
 */
@Service
public class RepairDraftWriteStrategy implements DraftWriteStrategy {

    private final ScriptService scriptService;

    public RepairDraftWriteStrategy(ScriptService scriptService) {
        this.scriptService = scriptService;
    }

    @Override
    public String objectType() {
        return DraftObjectType.SCRIPT_REPAIR.wireName;
    }

    @Override
    public Integer land(Map<String, Object> draftRow, long operatorId) {
        return land(draftRow, operatorId, null);
    }

    @Override
    public Integer land(Map<String, Object> draftRow, long operatorId, String selectedAction) {
        long caseId = ((Number) draftRow.get("target_id")).longValue();
        int baseVersion = ((Number) draftRow.get("base_version")).intValue();
        ScriptInfo current = scriptService.getByCaseId(caseId);
        if (current == null) {
            throw new ServiceException("This case currently has no script, so the repair draft cannot land: "
                    + "add a script for the case from the chat dock panel first, then re-confirm the "
                    + "repair draft card",
                    BizErrorCode.NOT_FOUND);
        }
        if (current.version() != baseVersion
                && !DraftWriteStrategy.ACTION_FORCE.equals(selectedAction)) {
            // Optimistic lock: the proposal was cut against a stale script
            // line. Refused with the gate-baseline wording — both versions
            // the refresh/re-analyse dead-end is retired); a force choice
            // replays the repaired script onto the current line.
            throw new ServiceException("The script was modified by someone else (draft anchored on version "
                    + baseVersion + ", live version " + current.version() + "), so this repair was not written: "
                    + "re-confirm against the latest version, or choose keep-this-repair on the draft card to "
                    + "let this repair land directly",
                    BizErrorCode.VERSION_CONFLICT);
        }
        ScriptInfo saved = scriptService.saveRepaired(caseId,
                (String) draftRow.get("schema_version"), (String) draftRow.get("payload_json"));
        return saved.version();
    }
}
