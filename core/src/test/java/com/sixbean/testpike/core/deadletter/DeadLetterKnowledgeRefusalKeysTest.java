package com.sixbean.testpike.core.deadletter;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.deadletter.api.controller.DeadLetterLedgerInternalController;
import com.sixbean.testpike.core.deadletter.api.dto.DeadLetterBrowseQuery;
import com.sixbean.testpike.core.deadletter.domain.component.DeadLetterFailureClass;
import com.sixbean.testpike.core.deadletter.domain.service.impl.DeadLetterLedgerQueryServiceImpl;
import com.sixbean.testpike.core.deadletter.domain.service.impl.DeadLetterReplayServiceImpl;
import com.sixbean.testpike.core.knowledge.domain.service.impl.KnowledgeDocServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The dead-letter replay/void/browse doors and the knowledge document doors
 * refuse with a stable message key so the page renders the reader-language
 * sentence while the Chinese text stays the readable fallback. Filters given
 * by the caller echo their raw value back as a positional parameter.
 */
class DeadLetterKnowledgeRefusalKeysTest {

    private final NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);
    private final DeadLetterReplayServiceImpl replay =
            new DeadLetterReplayServiceImpl(named, mock(RabbitTemplate.class));
    private final DeadLetterLedgerQueryServiceImpl query = new DeadLetterLedgerQueryServiceImpl(named);
    private final KnowledgeDocServiceImpl knowledge = new KnowledgeDocServiceImpl(named);

    private static void assertRefusalKey(ValidationException refusal, String expectedKey,
                                         Object... expectedParams) {
        assertNotNull(refusal.refusalKey(),
                "refusal must carry a dictionary key: " + refusal.getMessage());
        assertEquals(expectedKey, refusal.refusalKey().key());
        assertArrayEquals(expectedParams, refusal.refusalKey().params());
    }

    @Test
    void batchReplayRejectsMissingFailureClassWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> replay.replayByFailureClass("case.dlq", null, false, "ops"));

        assertRefusalKey(refusal, "deadletter.replay.failure_class_required");
    }

    @Test
    void batchReplayRejectsMissingQueueNameWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> replay.replayByFailureClass("  ", DeadLetterFailureClass.UNKNOWN, false, "ops"));

        assertRefusalKey(refusal, "deadletter.replay.queue_required");
    }

    @Test
    void replayRejectsMissingOperatorWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> replay.replayOne(5L, false, "  "));

        assertRefusalKey(refusal, "deadletter.replay.operator_required");
    }

    @Test
    void voidRejectsBlankReasonWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> replay.voidLedger(5L, "  ", "ops"));

        assertRefusalKey(refusal, "deadletter.void.reason_required");
    }

    @Test
    void browseRejectsUnknownFailureClassWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> query.browse(new DeadLetterBrowseQuery(null, "no-such-class", "pending", 1, 20)));

        assertRefusalKey(refusal, "deadletter.query.failure_class_invalid", "no-such-class");
    }

    @Test
    void controllerRejectsUnknownFailureClassWithKey() {
        DeadLetterLedgerInternalController controller =
                new DeadLetterLedgerInternalController(null, null);

        ValidationException refusal = assertThrows(ValidationException.class,
                () -> controller.replayByClass("case.dlq", "no-such-class", false));

        assertRefusalKey(refusal, "deadletter.internal.failure_class_invalid", "no-such-class");
    }

    @Test
    void documentListRejectsUnknownSourceTypeWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> knowledge.list(1L, "no-such-source", null, 1, 20));

        assertRefusalKey(refusal, "knowledge.doc.source_type_invalid", "no-such-source");
    }

    @Test
    void documentListRejectsUnknownStatusWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> knowledge.list(1L, null, "no-such-status", 1, 20));

        assertRefusalKey(refusal, "knowledge.doc.status_invalid", "no-such-status");
    }

    @Test
    void documentDetailRejectsMissingDocumentWithKey() {
        when(named.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());

        ValidationException refusal = assertThrows(ValidationException.class,
                () -> knowledge.detail(9L));

        assertRefusalKey(refusal, "knowledge.doc.missing", 9L);
    }
}
