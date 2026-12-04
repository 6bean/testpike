package com.sixbean.testpike.core.mock.domain.component;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Single source of the "is anything still holding this space open" question
 * . Both consumers — the manual retire edge in
 * MockSpaceServiceImpl.transition and the scheduled expiry sweep in
 * MockSpaceExpirySweeper — ask the same gate, so a space whose cassette box is
 * open can never be retired or deleted down one path while the other allows it.
 * <p>Blocking references: an open recording (tp_mock_recording.status='recording' —
 * stopped/promoted/failed boxes are sealed history and never block), plus since the
 * M8 merge the declarative bindings of ruling C-4 — live (not soft-deleted)
 * test cases and active regression suites naming the space as their mock scope.
 * A space that a case or suite still runs against must not be retired out from
 * under them; both reason families are counted here, never as second queries
 * scattered in callers.
 */
@Component
public class MockSpaceReferenceGate {

    private final NamedParameterJdbcTemplate jdbc;

    public MockSpaceReferenceGate(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Reference counts per family (all zero = free to retire/delete).
     * The caller renders the refusal from these counts, so the wording stays
     * in one place and the gate only counts.
     */
    public MockSpaceReferences blockingReferences(long spaceId) {
        Integer open = jdbc.queryForObject("""
                SELECT count(*) FROM tp_mock_recording
                 WHERE space_id = :sid AND status = 'recording'
                """, new MapSqlParameterSource("sid", spaceId), Integer.class);
        Integer cases = jdbc.queryForObject("""
                SELECT count(*) FROM tp_test_case
                 WHERE mock_space_id = :sid AND deleted = 0
                """, new MapSqlParameterSource("sid", spaceId), Integer.class);
        Integer suites = jdbc.queryForObject("""
                SELECT count(*) FROM tp_regression_suite
                 WHERE mock_space_id = :sid AND status = 1
                """, new MapSqlParameterSource("sid", spaceId), Integer.class);
        return new MockSpaceReferences(open == null ? 0 : open,
                cases == null ? 0 : cases,
                suites == null ? 0 : suites);
    }
}
