package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Golden pack contract for intent selection: the pack is a shipped resource, so
 * a malformed row must be refused at load time with the offending sample named -
 * never silently read as a silence sample (a misspelled expected-tool field
 * would otherwise turn "wrong tool" into "expected silence" and hide the
 * regression the pack exists to catch).
 */
class ToolSelectionGoldenSetLoaderTest {

    private static final ToolSelectionGoldenSetLoader LOADER = new ToolSelectionGoldenSetLoader(ToolSelectionFixtures.MAPPER);

    @Test
    void shipped_pack_loads_and_every_sample_is_judgeable() {
        List<ToolSelectionGoldenSample> pack = LOADER.load();

        assertTrue(pack.size() >= 12, "pack must carry a usable sample count, got " + pack.size());
        assertEquals(pack.size(), pack.stream().map(ToolSelectionGoldenSample::id).distinct().count(),
                "sample ids must be unique");
        assertTrue(pack.stream().anyMatch(ToolSelectionGoldenSample::expectsSilence),
                "pack must carry silence samples");
        assertTrue(pack.stream().anyMatch(s -> !s.expectsSilence()),
                "pack must carry tool-expected samples");
        for (ToolSelectionGoldenSample sample : pack) {
            assertFalse(sample.utterance().isBlank(), "sample " + sample.id() + " carries a blank utterance");
        }
    }

    @Test
    void shipped_pack_scores_perfect_on_its_own_expectations() {
        List<ToolSelectionGoldenSample> pack = LOADER.load();
        List<ToolSelectionActual> perfect = new ArrayList<>();
        for (ToolSelectionGoldenSample sample : pack) {
            perfect.add(new ToolSelectionActual(sample.id(), sample.expectedTool(), sample.expectedArguments()));
        }

        ToolSelectionReport report = ToolSelectionJudge.evaluate(pack, perfect);

        assertTrue(report.passed(), "a pack replayed against its own expectations must pass: " + report.misses());
        assertEquals(1.0d, report.toolAccuracy());
        assertEquals(1.0d, report.argumentAccuracy());
        assertEquals(1.0d, report.silenceHonesty());
    }

    @Test
    void refuses_a_blank_utterance_naming_the_sample() {
        ValidationException refused = assertThrows(ValidationException.class, () -> LOADER.parse("""
                {"samples":[{"id":4,"utterance":"  ","expectedTool":"trace.search"}]}
                """));

        assertTrue(refused.getMessage().contains("sample 4"), refused.getMessage());
        assertTrue(refused.getMessage().contains("utterance"), refused.getMessage());
    }

    @Test
    void refuses_a_duplicate_sample_id() {
        ValidationException refused = assertThrows(ValidationException.class, () -> LOADER.parse("""
                {"samples":[
                  {"id":7,"utterance":"search the failed step for timeout","expectedTool":"trace.search"},
                  {"id":7,"utterance":"show me what went wrong","expectedTool":"trace.search"}
                ]}
                """));

        assertTrue(refused.getMessage().contains("sample 7"), refused.getMessage());
        assertTrue(refused.getMessage().contains("duplicate"), refused.getMessage());
    }

    @Test
    void refuses_an_unreadable_field_name() {
        ValidationException refused = assertThrows(ValidationException.class, () -> LOADER.parse("""
                {"samples":[{"id":9,"utterance":"search for timeout","expectedtool":"trace.search"}]}
                """));

        assertTrue(refused.getMessage().contains("sample 9"), refused.getMessage());
        assertTrue(refused.getMessage().contains("expectedtool"), refused.getMessage());
    }

    @Test
    void refuses_an_empty_pack() {
        ValidationException refused = assertThrows(ValidationException.class, () -> LOADER.parse("""
                {"samples":[]}
                """));

        assertTrue(refused.getMessage().contains("eval/tool-selection-golden.json"),
                refused.getMessage());
    }

    @Test
    void refuses_a_silence_sample_that_carries_arguments() {
        ValidationException refused = assertThrows(ValidationException.class, () -> LOADER.parse("""
                {"samples":[{"id":11,"utterance":"hello there","expectedArguments":{"keyword":"x"}}]}
                """));

        assertTrue(refused.getMessage().contains("sample 11"), refused.getMessage());
        assertTrue(refused.getMessage().contains("silence"), refused.getMessage());
    }

    @Test
    void refuses_non_object_expected_arguments() {
        ValidationException refused = assertThrows(ValidationException.class, () -> LOADER.parse("""
                {"samples":[{"id":12,"utterance":"find the timeout step","expectedTool":"trace.search",
                             "expectedArguments":["keyword"]}]}
                """));

        assertTrue(refused.getMessage().contains("sample 12"), refused.getMessage());
        assertTrue(refused.getMessage().contains("expectedArguments"), refused.getMessage());
    }
}
