package com.sixbean.testpike.core.knowledge.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.knowledge.api.dto.KnowledgeHitInput;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * Knowledge-hit refusals must carry the stable message key so the hit ledger can
 * render them in the reader's language while the backend sentence stays the
 * fallback for older clients.
 */
class KnowledgeHitRefusalKeysTest {

    private final KnowledgeHitServiceImpl service =
            new KnowledgeHitServiceImpl(mock(NamedParameterJdbcTemplate.class));

    @Test
    void missingDocIdCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.record(List.of(new KnowledgeHitInput(null, 7L, "search", List.of("c1")))));

        assertEquals("knowledge.hit.docIdMissing", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void blankSceneCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.record(List.of(new KnowledgeHitInput(5L, 7L, "  ", List.of("c1")))));

        assertEquals("knowledge.hit.sceneMissing", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }
}
