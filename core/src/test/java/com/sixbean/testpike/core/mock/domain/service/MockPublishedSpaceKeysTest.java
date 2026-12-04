package com.sixbean.testpike.core.mock.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.mock.api.dto.MockSpaceInput;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Published-space handle listing : the resident traffic plane polls this list
 * on every refresh round to decide which spaces stay pinned and which handles
 * must be dropped, so the list has to be exactly "status = published" and
 * stable in order.
 * <p>Verified spectrum: (1) a fresh run token is not listed before its spaces
 * exist (the read is not a friendly always-on list); (2) a draft space never
 * appears, because pinning a draft would serve stubs operators have not
 * released; (3) a published space appears; (4) a retired space disappears
 * again, so a traffic plane that retains only this list stops serving it at
 * once; (5) the list comes back in ascending space-key order, so the loader
 * sees a stable poll result instead of a reshuffled one each round.
 * <p>Real dev database, zero mocks (same posture as MockSpaceLifecycleTest).
 */
@SpringBootTest(classes = CoreApplication.class)
class MockPublishedSpaceKeysTest {

    @Autowired
    private MockSpaceService spaceService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long newProject() {
        String code = "pks" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_project (name, code, status) VALUES (?, ?, 1) RETURNING id",
                Long.class, code, code);
    }

    /** A key that only this test run can own, so shared-database rows never leak in. */
    private long newDraftSpace(String key) {
        return spaceService.create(newProject(), new MockSpaceInput("Space " + key, key, null,
                null, "prefix", "none", null, null, 100, null));
    }

    private List<String> publishedKeysOwnedBy(String token) {
        return spaceService.listPublishedSpaceKeys().stream()
                .filter(key -> key.contains(token))
                .toList();
    }

    @Test
    void listsOnlyPublishedSpaceKeysInAscendingOrder() {
        String token = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        assertTrue(publishedKeysOwnedBy(token).isEmpty(),
                "a fresh token must not be listed before any of its spaces exist");

        String draftKey = "pks2-" + token + "-d";
        String firstKey = "pks2-" + token + "-a";
        String secondKey = "pks2-" + token + "-b";
        String retiredKey = "pks2-" + token + "-r";

        newDraftSpace(draftKey);
        long firstId = newDraftSpace(firstKey);
        long secondId = newDraftSpace(secondKey);
        long retiredId = newDraftSpace(retiredKey);

        spaceService.transition(firstId, 1, 0);
        spaceService.transition(secondId, 1, 0);
        spaceService.transition(retiredId, 1, 0);
        spaceService.transition(retiredId, 2, 1);

        assertEquals(List.of(firstKey, secondKey), publishedKeysOwnedBy(token),
                "only published spaces are listed, ascending by space key; draft and retired stay invisible");
    }
}
