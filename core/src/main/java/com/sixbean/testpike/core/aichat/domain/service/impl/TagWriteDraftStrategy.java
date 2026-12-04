package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.component.DraftObjectType;
import com.sixbean.testpike.core.aichat.domain.component.DraftPayloadReads;
import com.sixbean.testpike.core.aichat.domain.component.DraftLandContext;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionService;
import com.sixbean.testpike.core.aichat.domain.service.DraftWriteStrategy;
import com.sixbean.testpike.core.tags.api.dto.TagCreateInput;
import com.sixbean.testpike.core.tags.api.dto.TagInfo;
import com.sixbean.testpike.core.tags.api.dto.TagMergeInput;
import com.sixbean.testpike.core.tags.api.dto.TagRenameInput;
import com.sixbean.testpike.core.tags.domain.service.TagService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Tag-write landing strategy behind the generic draft door (tool-surface
 * clearing batch stage 2, first cleared domain): one confirmed dialog
 * proposal creates, renames or merges a tag-dictionary row through the SAME
 * TagService chain the human UI uses — same-project duplicate refusal,
 * reference migration on merge and audit all come free, never a parallel
 * write path (red line: no second tag save).
 * <p>Three shapes keyed off the payload itself:
 * <ul>
 * <li>name, no tagId/fromTagId = create into the session's project (the
 * ledger row's target_id is pinned back with the new tag id);</li>
 * <li>tagId + newName = rename;</li>
 * <li>fromTagId + toTagId = merge (relations move, from-tag deleted).</li>
 * </ul>
 * <p>Attribution guard (H1): a rename/merge aimed at a tag outside the
 * session's project is refused (40301) before anything moves — same rule as
 * {@link CaseWriteDraftStrategy}: the door covers WHO may confirm, this
 * covers WHAT the draft may touch. The tag dictionary has no per-row version
 * ledger, so the landing returns null (no applied version to journal) and
 * business refusals (duplicate name, dangling reference) surface as
 * TagService's own human-readable errors, never reworded here.
 */
@Service
public class TagWriteDraftStrategy implements DraftWriteStrategy {

    private final TagService tagService;
    private final ChatSessionService sessionService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public TagWriteDraftStrategy(TagService tagService,
                                 ChatSessionService sessionService,
                                 JdbcTemplate jdbcTemplate) {
        this.tagService = tagService;
        this.sessionService = sessionService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public String objectType() {
        return DraftObjectType.TAG_WRITE.wireName;
    }

    @Override
    public Integer land(Map<String, Object> draftRow, long operatorId) {
        DraftLandContext ctx = DraftLandContext.open(draftRow, sessionService, objectMapper,
                "The AI tag draft payload could not be parsed, so the confirmed write was rejected -- ask the AI to generate a new proposal");
        JsonNode body = ctx.body();
        long draftId = ctx.draftId(), sessionId = ctx.sessionId(), projectId = ctx.projectId();
        long fromTagId = body.path("fromTagId").asLong(0L);
        if (fromTagId > 0) {
            return landMerge(draftRow, projectId, body, fromTagId, operatorId);
        }
        long tagId = body.path("tagId").asLong(0L);
        if (tagId > 0) {
            return landRename(projectId, body, tagId, operatorId);
        }
        return landCreate(draftId, projectId, body, operatorId);
    }

    private Integer landCreate(long draftId, long projectId, JsonNode body, long operatorId) {
        String name = DraftPayloadReads.text(body, "name");
        if (name == null || name.isBlank()) {
            throw new ServiceException("The tag draft is missing the tag name (field name is empty), so the tag cannot be created"
                    + " -- add a name in the conversation (e.g. \"regression smoke\") and the system will issue a new draft card (entry: chat dock -> draft card)",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.tagDraftIsMissing");
        }
        Integer type = body.hasNonNull("type") && body.get("type").isNumber()
                ? body.get("type").asInt() : null;
        TagInfo created = tagService.create(operatorId,
                new TagCreateInput(projectId, name.trim(), type));
        jdbcTemplate.update("UPDATE tp_ai_chat_draft SET target_id = ?, updated_at = now() "
                + "WHERE id = ?", created.id(), draftId);
        return null;
    }

    private Integer landRename(long projectId, JsonNode body, long tagId, long operatorId) {
        requireSameProject(tagId, projectId);
        String newName = DraftPayloadReads.text(body, "newName");
        if (newName == null || newName.isBlank()) {
            throw new ServiceException("The tag draft is missing the new name (field newName is empty), so the rename was not run"
                    + " -- provide the target name in the conversation (e.g. \"performance baseline\") and the system will issue a new draft card (entry: chat dock -> draft card)",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.tagDraftIsMissing2");
        }
        tagService.rename(operatorId, tagId, new TagRenameInput(newName.trim()));
        return null;
    }

    private Integer landMerge(Map<String, Object> draftRow, long projectId, JsonNode body,
                              long fromTagId, long operatorId) {
        long toTagId = body.path("toTagId").asLong(0L);
        // The ledger anchors the from-tag (rename and merge share target_id);
        // a payload that moved away from its anchor is a tampered snapshot.
        Object rowTarget = draftRow.get("target_id");
        long anchored = rowTarget == null ? 0L : ((Number) rowTarget).longValue();
        if (anchored > 0 && anchored != fromTagId) {
            throw new ServiceException("The draft's source tag (id " + fromTagId + ") is not the tag this card was anchored on (id "
                    + anchored + "), so the merge was not run -- this proposal is stale;"
                    + " please request the tag merge again in the chat dock on the right and accept it immediately (entry: chat dock -> draft card)",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.draftSSourceTag", fromTagId, anchored);
        }
        if (toTagId <= 0) {
            throw new ServiceException("The tag draft is missing the merge target (field toTagId is empty), so the merge was not run"
                    + " -- please say which tag to merge into in the conversation (e.g. merge tag A into tag B) and the system will issue a new draft card (entry: chat dock -> draft card)",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.draft.tagDraftIsMissing3");
        }
        requireSameProject(fromTagId, projectId);
        requireSameProject(toTagId, projectId);
        tagService.merge(operatorId, new TagMergeInput(fromTagId, toTagId));
        return null;
    }

    /** H1 attribution: both tags of the proposal must live in the session project. */
    private void requireSameProject(long tagId, long projectId) {
        TagInfo tag = tagService.get(tagId);
        if (tag.projectId() != projectId) {
            throw new ServiceException("The tag " + tagId + " targeted by this draft is not in the current session project (project "
                    + projectId + "), so the confirmed write was rejected"
                    + " -- switch to the tag's project with the project selector in the top bar, or ask the AI to create the tag again in this project",
                    BizErrorCode.FORBIDDEN).withMessageKey("aichat.draft.tagTargetedByThis", tagId, projectId);
        }
    }

}
