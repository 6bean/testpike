package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.judge.api.dto.EvalSetVersionView;
import com.sixbean.testpike.core.judge.api.dto.SampleInput;
import com.sixbean.testpike.core.judge.api.dto.SampleView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Honest-refusal regression source contract (BI batch, honest-regression enum).
 *
 * <p>The regression seed writes tp_judge_sample rows whose source column carries
 * the new {@code honest-regression} origin. Both doors must accept it: the DB
 * CHECK constraint (widened by the migration replay) and the publish service
 * whitelist. Unknown origins must stay rejected on both doors — the negative
 * guard proves the widened set is exactly five values, not an unpinning.
 */
@SpringBootTest(classes = CoreApplication.class)
class JudgeSampleHonestRegressionSourceTest {

    private static final String FIXTURE_LIKE = "honestSrc.%";
    private static final String HONEST_SOURCE = "honest-regression";

    @Autowired
    private JudgeSampleService judgeSampleService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanFixture() {
        jdbcTemplate.update("DELETE FROM tp_judge_sample WHERE set_name LIKE ?", FIXTURE_LIKE);
    }

    @Test
    void publishAcceptsHonestRegressionOrigin() {
        EvalSetVersionView pub = judgeSampleService.publish("honestSrc.service", List.of(
                new SampleInput("no-permission prompt", "refusal", List.of(), HONEST_SOURCE, 0)), 9102L);
        assertEquals(1, pub.sampleCount());
        List<SampleView> rows = judgeSampleService.listSamples("honestSrc.service", 1);
        assertEquals(HONEST_SOURCE, rows.get(0).source());
    }

    @Test
    void publishStillRejectsUnknownOrigin() {
        assertThrows(ValidationException.class, () -> judgeSampleService.publish(
                "honestSrc.guard", List.of(
                        new SampleInput("x", "y", List.of(), "honest-regress", 0)), 9102L));
    }

    @Test
    void dbCheckAcceptsHonestRegressionAndRejectsUnknownOrigin() {
        jdbcTemplate.update("INSERT INTO tp_judge_sample "
                + "(set_name, version, snapshot_digest, input, expected, reference_docs, source, sensitive) "
                + "VALUES ('honestSrc.check', 1, ?, 'probe', 'refusal', '[]'::jsonb, ?, 0)",
                "0".repeat(64), HONEST_SOURCE);
        Integer kept = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_judge_sample WHERE set_name = 'honestSrc.check'", Integer.class);
        assertEquals(1, kept);
        assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                "INSERT INTO tp_judge_sample "
                        + "(set_name, version, snapshot_digest, input, expected, reference_docs, source, sensitive) "
                        + "VALUES ('honestSrc.check', 1, ?, 'probe', 'refusal', '[]'::jsonb, ?, 0)",
                "0".repeat(64), "bogus-origin"));
    }
}
