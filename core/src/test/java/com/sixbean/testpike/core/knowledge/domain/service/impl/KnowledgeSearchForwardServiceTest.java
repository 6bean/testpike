package com.sixbean.testpike.core.knowledge.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.knowledge.infrastructure.remote.client.AiServiceKnowledgeClient;
import com.sixbean.testpike.core.knowledge.infrastructure.remote.client.RestAiServiceKnowledgeClient;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the knowledge search forwarding face.
 *
 * <p>Three properties matter and each is pinned here: the query travels to the ai leg unchanged
 * (no second copy of the defaults or of the ranking), an upstream refusal is re-emitted as-is
 * (the ai leg owns the codes and the sentences), and an unreachable ai-service produces a refusal
 * that names the dependency, the exact endpoint and the installation key to check.
 *
 * <p>The unreachable case runs against a really closed port instead of a stubbed throw: the
 * transport translation is the code under test, so the transport has to be real.
 */
class KnowledgeSearchForwardServiceTest {

    @Test
    void queryTravelsToTheAiLegUnchanged() {
        RecordingClient client = new RecordingClient();
        KnowledgeSearchServiceImpl service = new KnowledgeSearchServiceImpl(client);

        List<Map<String, Object>> passages = service.search(7L, "login timeout", "case_generation", 5, 42L);

        assertEquals(List.of("p1", "p2"), passages.stream().map(row -> row.get("id")).toList());
        assertEquals(List.of("7|login timeout|case_generation|5|42"), client.calls);
    }

    @Test
    void upstreamRefusalIsReEmittedAsIs() {
        ServiceException upstream = new ServiceException("query must not be blank", 40001)
                .withMessageKey("knowledge.search.query_missing");
        KnowledgeSearchServiceImpl service = new KnowledgeSearchServiceImpl(
                new AiServiceKnowledgeClient() {
                    @Override
                    public List<Map<String, Object>> search(Long projectId, String query, String scene,
                                                            Integer topK, Long taskId) {
                        throw upstream;
                    }
                });

        ServiceException thrown = assertThrows(ServiceException.class,
                () -> service.search(7L, " ", null, null, null));

        assertSame(upstream, thrown);
        assertEquals("knowledge.search.query_missing", thrown.getMessageKey());
        assertEquals(40001, thrown.getCode());
    }

    @Test
    void unreachableAiServiceNamesTheEndpointAndTheInstallationKey() {
        RestAiServiceKnowledgeClient client =
                new RestAiServiceKnowledgeClient("http://127.0.0.1:1", 1);

        ServiceException thrown = assertThrows(ServiceException.class,
                () -> client.search(7L, "login", null, null, null));

        String text = thrown.getMessage();
        assertTrue(text.contains("ai-service"), "refusal must name the dependency: " + text);
        assertTrue(text.contains(RestAiServiceKnowledgeClient.BASE_URL_KEY),
                "refusal must name the installation key: " + text);
        assertTrue(text.contains("http://127.0.0.1:1/internal/knowledge/search"),
                "refusal must name the tried endpoint: " + text);
    }

    /** Records the arguments of each hop so the passthrough can be asserted without a mock framework. */
    private static final class RecordingClient implements AiServiceKnowledgeClient {

        private final List<String> calls = new ArrayList<>();

        @Override
        public List<Map<String, Object>> search(Long projectId, String query, String scene, Integer topK,
                                                Long taskId) {
            calls.add(projectId + "|" + query + "|" + scene + "|" + topK + "|" + taskId);
            return List.of(Map.of("id", "p1"), Map.of("id", "p2"));
        }
    }
}
