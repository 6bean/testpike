package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.aichat.ChatContextKeys;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionListItemInfo;
import com.sixbean.testpike.core.aichat.api.dto.ChatSessionPageView;
import com.sixbean.testpike.core.aichat.domain.component.ChatSessionContextMerge;
import com.sixbean.testpike.core.aichat.domain.component.ChatSessionContextMergeOutcome;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionService;
import com.sixbean.testpike.core.aichat.infrastructure.dataobject.ChatSessionRow;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * Dialog session shell implementation . Data path follows the
 * house style: NamedParameterJdbcTemplate + BeanPropertyRowMapper, DO stays in
 * infrastructure and exits through {@link ChatSessionRow#toInfo}.
 * <p>Validation pinned here (single point, adjudication document (context whitelist section)):
 * the context field must be a JSON <em>object</em> — arrays and garbage are
 * refused so "dump everything the user knows into the prompt" is structurally
 * impossible through this door.
 */
@Service
public class ChatSessionServiceImpl implements ChatSessionService {

    private static final String SELECT_COLUMNS = """
            SELECT id, project_id, user_id, title, source,
                   context_json::text AS context_json, status, last_seq, total_tokens
            FROM tp_ai_chat_session
            """;

    /** Bound of tp_ai_chat_session.title — rename refuses beyond it, auto-title cuts below. */
    static final int TITLE_MAX_CHARS = 200;
    /**
 * Shared auto-title bound : the dock previews the first question at
 * the same width, so the list row and the stored auto-title never disagree
 * (one number, referenced by both doors — not two copies that drift).
 */
    public static final int AUTO_TITLE_MAX_CHARS = 60;

    /** Session ledger status values (tp_ai_chat_session.status CHECK domain). */
    private static final int STATUS_ACTIVE = 0;
    private static final int STATUS_ARCHIVED = 1;

    /** S-group contract bound for the history page — the panel never asks for more. */
    private static final int MAX_PAGE_SIZE = 100;

    /**
 * Navigation identifiers a page context may carry (adjudication document,
 * context whitelist section): route path, the session's own project, one
 * object id, one execution id, one change-analysis id (AL batch segment
 * B: the disposition view opens a deep-linked session anchored on the
 * analysis). Anything else at this door is refused.
 */
    private static final Set<String> ALLOWED_CONTEXT_KEYS = ChatContextKeys.DOOR_KEYS;

    private final NamedParameterJdbcTemplate named;
    private final ObjectMapper objectMapper;
    /** Registered-help-domain reader; null only in pure unit shapes, where every domain fails verification. */
    private final com.sixbean.testpike.core.help.domain.service.HelpService helpService;

    public ChatSessionServiceImpl(NamedParameterJdbcTemplate named, ObjectMapper objectMapper,
                                  com.sixbean.testpike.core.help.domain.service.HelpService helpService) {
        this.named = named;
        this.objectMapper = objectMapper;
        this.helpService = helpService;
    }

    @Override
    public ChatSessionInfo create(long projectId, long userId, String title, int source, String contextJson) {
        if (source < 1 || source > 3) {
            throw new ServiceException("The session entry type must be 1 (chat dock), 2 (standalone page) or 3"
                    + " (badge deep link); conversations started from the page carry this parameter automatically, and API integrations must pass source as 1, 2 or 3 and retry",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.sessionEntryTypeMust");
        }
        // A blank title is legal from on: the session lands as the empty
        // placeholder and the first sealed user question names it (applyAutoTitle).
        // Refusing "no title yet" was punishing the honest flow — open a chat,
        // then ask — and pushed the browser to fake a title before anything was said.
        String storedTitle = title == null || title.isBlank() ? "" : title.strip();
        String normalizedContext = normalizeContextWhitelist(contextJson, projectId);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("projectId", projectId)
                .addValue("userId", userId)
                .addValue("title", storedTitle)
                .addValue("source", source)
                .addValue("context", normalizedContext);
        Long id = named.queryForObject(
                "INSERT INTO tp_ai_chat_session (project_id, user_id, title, source, context_json) "
                        + "VALUES (:projectId, :userId, :title, :source, CAST(:context AS jsonb)) "
                        + "RETURNING id", params, Long.class);
        return findById(id);
    }

    @Override
    public ChatSessionInfo requireOwned(long sessionId, long userId) {
        ChatSessionInfo info = findById(sessionId);
        if (info.userId() != userId) {
            throw new ServiceException("This chat session belongs to another user, so access was refused"
                    + " -- pick one of your own sessions in the history dialog list, or start over from the new-conversation dialog", BizErrorCode.FORBIDDEN).withMessageKey("aichat.chat.session.chatSessionBelongsTo");
        }
        return info;
    }

    @Override
    public ChatSessionInfo findById(long sessionId) {
        // queryForObject throws EmptyResultDataAccessException on a miss (the
        // null guard below was unreachable), which the global handler folded
        // into the generic 50000. Read the row as a list so an unknown id
        // reaches the named NOT_FOUND refusal instead.
        ChatSessionRow row = named.query(SELECT_COLUMNS + " WHERE id = :id",
                new MapSqlParameterSource("id", sessionId),
                new BeanPropertyRowMapper<>(ChatSessionRow.class))
                .stream().findFirst().orElse(null);
        if (row == null) {
            throw new ServiceException("This chat session does not exist or was already deleted"
                    + " -- reopen a session from the history dialog list, or start a new conversation when the list has none", BizErrorCode.NOT_FOUND).withMessageKey("aichat.chat.session.chatSessionDoesNot");
        }
        return row.toInfo();
    }

    @Override
    @Transactional
    public ChatSessionInfo rename(long sessionId, long userId, String title) {
        requireOwned(sessionId, userId);
        if (title == null || title.isBlank()) {
            throw new ServiceException("The session title cannot be empty"
                    + " -- use Rename on the session row in the history dialog list to set a title; an untitled session is named automatically after its first question", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.sessionTitleCannotBe");
        }
        String stripped = title.strip();
        if (stripped.length() > TITLE_MAX_CHARS) {
            throw new ServiceException("The session title is limited to " + TITLE_MAX_CHARS + " characters; the current title has "
                    + stripped.length() + ", shorten it before saving"
                    + " -- use Rename on the session row in the history dialog list and keep it within " + TITLE_MAX_CHARS + " characters", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.sessionTitleIsLimited", TITLE_MAX_CHARS, stripped.length(), TITLE_MAX_CHARS);
        }
        // Deliberately no updated_at bump: the history list is ordered by
        // conversation traffic. A rename is bookkeeping — it must not jump a
        // month-old thread to the top of the panel.
        named.update("UPDATE tp_ai_chat_session SET title = :title WHERE id = :sessionId",
                new MapSqlParameterSource().addValue("title", stripped).addValue("sessionId", sessionId));
        return findById(sessionId);
    }

    @Override
    @Transactional
    public ChatSessionInfo archive(long sessionId, long userId) {
        ChatSessionInfo current = requireOwned(sessionId, userId);
        if (current.status() == STATUS_ARCHIVED) {
            // Idempotent by design: the panel's archive action on an already
            // parked session is a no-op, not an error the user must decode.
            return current;
        }
        // Archive never deletes: the row and every sealed turn stay reachable,
        // which is what makes the recycle surface able to bring a thread back.
        named.update("UPDATE tp_ai_chat_session SET status = " + STATUS_ARCHIVED + " WHERE id = :sessionId",
                new MapSqlParameterSource("sessionId", sessionId));
        return findById(sessionId);
    }

    @Override
    public void applyAutoTitle(long sessionId, String firstQuestion) {
        if (firstQuestion == null || firstQuestion.isBlank()) {
            return;
        }
        // Only the empty placeholder is named, in one statement: a hand-typed
        // title (and any later turn) can never be overwritten, and a racing
        // second question finds nothing left to name.
        String autoTitle = truncate(firstQuestion.strip(), AUTO_TITLE_MAX_CHARS);
        named.update("UPDATE tp_ai_chat_session SET title = :title, updated_at = now() "
                        + "WHERE id = :sessionId AND title = ''",
                new MapSqlParameterSource().addValue("title", autoTitle).addValue("sessionId", sessionId));
    }

    @Override
    public ChatSessionPageView listVisible(long userId, List<Long> projectIds, Integer status,
                                           Integer source, String keyword, int page, int pageSize) {
        if (page < 1) {
            throw new ServiceException("Page numbers start at 1"
                    + " -- list paging carries this automatically, and API integrations must pass page as an integer of 1 or greater and retry (the session list in AI chat)", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.pageNumbersStartAt");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new ServiceException("The page size must be between 1 and " + MAX_PAGE_SIZE
                    + " -- the list default paging carries this automatically, and API integrations must pass pageSize as an integer between 1 and " + MAX_PAGE_SIZE + " and retry (the session list in AI chat)", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.pageSizeMustBe", MAX_PAGE_SIZE, MAX_PAGE_SIZE);
        }
        // Owner scoping is structural, not a filter the caller may forget: the
        // user id is bound before any predicate is appended (AF-g horizontal line).
        // Optional filters carry an explicit CAST: Postgres cannot infer the type
        // of an untyped null parameter (? IS NULL would be a grammar error).
        StringBuilder where = new StringBuilder(" WHERE s.user_id = :userId")
                // An empty shell (zero messages) is noise the user cannot
                // recognise — it never enters the list ledger .
                .append(" AND EXISTS (SELECT 1 FROM tp_ai_chat_message m WHERE m.session_id = s.id)")
                .append(" AND s.status = CAST(:status AS smallint)");
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                // status=null asks for the active surface (0) — archived threads
                // only appear when the caller names status=1 explicitly.
                .addValue("status", status == null ? STATUS_ACTIVE : status);
        if (projectIds != null && !projectIds.isEmpty()) {
            where.append(" AND s.project_id IN (:projectIds)");
            params.addValue("projectIds", projectIds);
        }
        where.append(" AND (CAST(:source AS smallint) IS NULL OR s.source = CAST(:source AS smallint))");
        params.addValue("source", source);
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND s.title ILIKE CAST(:pattern AS text)");
            params.addValue("pattern", "%" + likeEscape(keyword.strip()) + "%");
        } else {
            params.addValue("pattern", null);
        }

        long total = named.queryForObject("SELECT count(*) FROM tp_ai_chat_session s" + where,
                params, Long.class);
        List<ChatSessionListItemInfo> rows = named.query(
                "SELECT s.id, s.project_id, s.title, s.source, s.status, s.updated_at, "
                        + "(SELECT count(*) FROM tp_ai_chat_message m WHERE m.session_id = s.id) AS message_count "
                        + "FROM tp_ai_chat_session s" + where
                        + " ORDER BY s.updated_at DESC, s.id DESC LIMIT :limit OFFSET :offset",
                params.addValue("limit", pageSize).addValue("offset", (long) (page - 1) * pageSize),
                (rs, rowNum) -> new ChatSessionListItemInfo(
                        rs.getLong("id"), rs.getLong("project_id"), rs.getString("title"),
                        rs.getInt("source"), rs.getInt("status"),
                        rs.getTimestamp("updated_at").toLocalDateTime(),
                        rs.getLong("message_count")));
        return new ChatSessionPageView(rows, total, page, pageSize);
    }

    /** Column-width cut (never splits a word boundary we cannot see — a hard cut at the bound). */
    private static String truncate(String value, int maxChars) {
        return value.length() <= maxChars ? value : value.substring(0, maxChars);
    }

    /** ILIKE metacharacters in a user-typed keyword are literal, not wildcards. */
    private static String likeEscape(String keyword) {
        return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /**
 * Whitelist context checks (single validation point for every entry door):
 * must be a JSON object; keys restricted to navigation identifiers (route /
 * projectId / objectId / executionId) so credentials or bulk user data
 * cannot ride in; values stay scalars (an object under a legal key would
 * be a smuggling channel); a projectId pointer that names a different
 * segment than the session's own is refused before the row is written.
 */
    @Override
    public String normalizeContextWhitelist(String contextJson, long sessionProjectId) {
        if (contextJson == null || contextJson.isBlank()) {
            return "{}";
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(contextJson);
        } catch (Exception e) {
            throw new ServiceException("The chat context is not valid JSON, so it was refused"
                    + " -- the page assembles this field automatically when switching projects or opening a deep link, and API integrations must pass a JSON object (route, projectId and similar fields inside braces) and retry (the AI chat page)", BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.chatContextIsNot");
        }
        if (!root.isObject()) {
            throw new ServiceException("The chat context must be a JSON object (only route, project or object identifier fields)"
                    + " -- for API integrations switch to the JSON object shape, carrying route and projectId fields inside braces; arrays or bare text are refused (the AI chat page)",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.chatContextMustBe");
        }
        root.fields().forEachRemaining(entry -> validateContextEntry(entry.getKey(), entry.getValue(), sessionProjectId));
        String sanitized = sanitizePageAnchorKeys(root);
        return sanitized == null ? contextJson : sanitized;
    }

    /** Bound for the anchor's help domain code (registered codes are short tags). */
    static final int HELP_DOMAIN_MAX_CHARS = 16;
    /** Bound for the anchor's page title; longer titles are clamped, never refused. */
    static final int PAGE_TITLE_MAX_CHARS = 120;

    /**
     * Fail-soft pass over the two page-anchor keys : a dirty
     * anchor (blank, over-long code, unregistered domain, non-text shape, or a
     * door without any registry to verify against) costs only the anchor — the
     * run keeps the rest of the context untouched. A clamped title is the only
     * in-place rewrite. Returns the new JSON text when anything changed, null
     * when the payload passes through byte-identical (zero drift for the
     * six-key legacy shape).
     */
    private String sanitizePageAnchorKeys(JsonNode root) {
        JsonNode domain = root.get("helpDomain");
        JsonNode title = root.get("pageTitle");
        boolean changed = false;
        com.fasterxml.jackson.databind.node.ObjectNode copy = null;
        if (domain != null) {
            String code = domain.isTextual() ? domain.asText().strip() : "";
            boolean registered = !code.isEmpty() && code.length() <= HELP_DOMAIN_MAX_CHARS
                    && helpService != null && helpService.hasAnyChapter(code);
            if (!registered) {
                copy = objectCopy(root, "helpDomain");
                copy.remove("helpDomain");
                changed = true;
            }
        }
        if (title != null) {
            if (!title.isTextual() || title.asText().isBlank()) {
                copy = objectCopy(copy == null ? root : copy, "pageTitle");
                copy.remove("pageTitle");
                changed = true;
            } else if (title.asText().length() > PAGE_TITLE_MAX_CHARS) {
                copy = objectCopy(copy == null ? root : copy, "pageTitle");
                copy.put("pageTitle", title.asText().substring(0, PAGE_TITLE_MAX_CHARS));
                changed = true;
            }
        }
        if (!changed) {
            return null;
        }
        try {
            return (copy != null ? copy : root).toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Working copy of the payload minus one key (taken lazily, only when a strip/clamp is due). */
    private com.fasterxml.jackson.databind.node.ObjectNode objectCopy(JsonNode root, String droppingKey) {
        if (root instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
            return (com.fasterxml.jackson.databind.node.ObjectNode) object.deepCopy();
        }
        com.fasterxml.jackson.databind.node.ObjectNode rebuilt = objectMapper.createObjectNode();
        root.fields().forEachRemaining(entry -> {
            if (!entry.getKey().equals(droppingKey)) {
                rebuilt.set(entry.getKey(), entry.getValue());
            }
        });
        return rebuilt;
    }

    /**
 * fold the question's validated anchor into the session
 * row. One SELECT + the pure merge component + an UPDATE only when the
 * fold actually moved something — replaying the same anchors writes
 * nothing (R28), and the activity cursor (last_seq) is untouched since
 * this fold follows the traffic the ledger rows already sealed.
 */
    @Override
    public void applyQuestionContext(long sessionId, String normalizedQuestionContext) {
        if (normalizedQuestionContext == null || normalizedQuestionContext.isBlank()) {
            return;
        }
        List<String> current = named.query(
                "SELECT context_json::text FROM tp_ai_chat_session WHERE id = :sessionId",
                new MapSqlParameterSource("sessionId", sessionId),
                (rs, rowNum) -> rs.getString(1));
        if (current.isEmpty()) {
            return;
        }
        ChatSessionContextMergeOutcome outcome =
                ChatSessionContextMerge.merge(current.get(0), normalizedQuestionContext);
        if (!outcome.changed()) {
            return;
        }
        named.update("UPDATE tp_ai_chat_session SET context_json = CAST(:merged AS jsonb) "
                        + "WHERE id = :sessionId",
                new MapSqlParameterSource()
                        .addValue("sessionId", sessionId)
                        .addValue("merged", outcome.mergedJson()));
    }

    private void validateContextEntry(String key, JsonNode value, long sessionProjectId) {
        if (!ALLOWED_CONTEXT_KEYS.contains(key)) {
            throw new ServiceException("The chat context field " + key + " is outside the allowed set (only route, projectId, objectId, executionId, analysisId and documentId are supported)"
                    + " -- for API integrations keep only the six field names listed above, remove this field and retry (the AI chat page)",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.chatContextFieldIs", key);
        }
        if (!value.isTextual() && !value.isNumber()
                && !("helpDomain".equals(key) || "pageTitle".equals(key))) {
            // The anchor keys tolerate any dirty shape (nested, blank) as a
            // strip in sanitizePageAnchorKeys — refusing a whole run over a
            // display hint would be the wrong trade.
            throw new ServiceException("The chat context field " + key + " must be text or a number; nested content is not accepted"
                    + " -- for API integrations replace it with a scalar value (a text or a number), drop objects or arrays and retry",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.chatContextFieldMust", key);
        }
        if ("projectId".equals(key) && value.asLong() != sessionProjectId) {
            throw new ServiceException("The chat context field projectId does not match the current project, so the cross-project context was refused"
                    + " -- switch to the session project with the project selector in the top bar, or start a new conversation in the current project (the project picker in the top bar)",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("aichat.chat.session.chatContextFieldProjectid");
        }
    }
}
