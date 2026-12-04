package com.sixbean.testpike.core.aichat.domain.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.service.impl.ChatSessionServiceImpl;
import com.sixbean.testpike.core.help.api.dto.HelpDocInfo;
import com.sixbean.testpike.core.help.domain.service.HelpService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 spectra of the page-anchor keys on the context door : a page that
 * opens (or asks inside) a dialog may ride two extra scalars so the retrieval
 * side can ground help chapters by page. The two keys fail SOFT — a dirty
 * value costs the anchor, never the run — while every pre-existing door rule
 * (foreign key refusal, nested refusal, cross-project refusal, byte-identical
 * passthrough when the new keys are absent) keeps its exact old shape.
 * <p>Infrastructure isolation only (L2 rule): the help-domain registry is an
 * in-memory stub; the real admin-core door pass is proven by the run-door
 * spectra that reuse the same single validation point.
 */
class ChatContextPageAnchorTest {

    private static final long PROJECT_ID = 7L;

    /** Door with no help registry wired (pure unit shape). */
    private static ChatSessionServiceImpl doorWithoutRegistry() {
        return new ChatSessionServiceImpl(null, new ObjectMapper(), null);
    }

    /** Door whose registry accepts exactly the given domain codes. */
    private static ChatSessionServiceImpl doorWithRegistry(Set<String> domains) {
        return new ChatSessionServiceImpl(null, new ObjectMapper(), new HelpRegistryStub(domains));
    }

    @Test
    void pageAnchorKeysRideTheDoorWhenTheRegistryKnowsTheDomain() {
        ChatSessionServiceImpl door = doorWithRegistry(Set.of("E", "AI"));

        String out = door.normalizeContextWhitelist(
                "{\"route\":\"/llm-configs\",\"projectId\":7,\"helpDomain\":\"E\",\"pageTitle\":\"LLM configs\"}",
                PROJECT_ID);

        assertTrue(out.contains("\"helpDomain\":\"E\""), "registered domain must survive the door: " + out);
        assertTrue(out.contains("\"pageTitle\""), "page title must survive the door: " + out);
    }

    @Test
    void unregisteredDomainIsStrippedAndTheRunIsNotRefused() {
        ChatSessionServiceImpl door = doorWithRegistry(Set.of("E"));

        String out = door.normalizeContextWhitelist(
                "{\"route\":\"/llm-configs\",\"projectId\":7,\"helpDomain\":\"ZZ\",\"pageTitle\":\"x\"}",
                PROJECT_ID);

        assertFalse(out.contains("ZZ"), "unknown domain must be stripped: " + out);
        assertTrue(out.contains("\"route\":\"/llm-configs\""), "the rest of the anchor stays: " + out);
    }

    @Test
    void nonScalarPageAnchorIsStrippedInsteadOfRefusingTheRun() {
        ChatSessionServiceImpl door = doorWithRegistry(Set.of("E"));

        String out = assertDoesNotThrow(() -> door.normalizeContextWhitelist(
                "{\"route\":\"/llm-configs\",\"projectId\":7,\"helpDomain\":{\"nested\":1}}", PROJECT_ID));

        assertFalse(out.contains("helpDomain"), "nested anchor value is dirty and must be stripped: " + out);
    }

    @Test
    void blankDomainAndOverlongTitleAreNeutralisedNotRefused() {
        ChatSessionServiceImpl door = doorWithRegistry(Set.of("E"));
        String longTitle = "T".repeat(300);

        String out = door.normalizeContextWhitelist(
                "{\"route\":\"/cases\",\"projectId\":7,\"helpDomain\":\"  \",\"pageTitle\":\"" + longTitle + "\"}",
                PROJECT_ID);

        assertFalse(out.contains("helpDomain"), "blank domain must be stripped: " + out);
        assertTrue(out.contains("\"pageTitle\""), "title stays, clamped: " + out);
        assertFalse(out.contains(longTitle), "title must be clamped below the bound: " + out);
    }

    @Test
    void missingRegistryNeverRescuesAnUnverifiableDomain() {
        String out = doorWithoutRegistry().normalizeContextWhitelist(
                "{\"route\":\"/llm-configs\",\"projectId\":7,\"helpDomain\":\"E\"}", PROJECT_ID);

        assertFalse(out.contains("helpDomain"),
                "without a registry the domain cannot be verified, so the anchor is dropped: " + out);
    }

    @Test
    void payloadsWithoutThePageAnchorKeysPassThroughByteIdentical() {
        String legacy = "{\"route\":\"/cases\",\"projectId\":7,\"objectId\":42}";

        assertEquals(legacy, doorWithRegistry(Set.of("E")).normalizeContextWhitelist(legacy, PROJECT_ID));
    }

    @Test
    void foreignKeysAndCrossProjectAnchorsKeepTheOldRefusals() {
        ChatSessionServiceImpl door = doorWithRegistry(Set.of("E"));

        assertThrows(ServiceException.class, () -> door.normalizeContextWhitelist(
                "{\"route\":\"/cases\",\"filter\":\"noise\"}", PROJECT_ID));
        assertThrows(ServiceException.class, () -> door.normalizeContextWhitelist(
                "{\"projectId\":8,\"helpDomain\":\"E\"}", PROJECT_ID));
    }

    /** In-memory help-domain registry; only the chapter-presence question is answered. */
    private static final class HelpRegistryStub implements HelpService {
        private final Set<String> domains;

        private HelpRegistryStub(Set<String> domains) {
            this.domains = domains;
        }

        @Override
        public List<HelpDocInfo> list(String lang) {
            return List.of();
        }

        @Override
        public List<HelpDocInfo> detail(String domainCode, String lang) {
            return List.of();
        }

        @Override
        public boolean hasCoverage(String domainCode, String lang) {
            return domains.contains(domainCode);
        }

        @Override
        public boolean hasAnyChapter(String domainCode) {
            return domains.contains(domainCode);
        }

        @Override
        public int persistGeneratedChapters(String domainCode, String lang, List<HelpDocInfo> chapters,
                                            String version, String operator) {
            return 0;
        }

        @Override
        public String refreshVersion(String version) {
            return version;
        }
    }
}
