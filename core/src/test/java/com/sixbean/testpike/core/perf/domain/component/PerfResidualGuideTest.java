package com.sixbean.testpike.core.perf.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Residual-cleanup guide tests (GB-4, ): the run report turns the launch-pinned
 * isolation declaration into a per-mode cleanup guide for the team. The platform
 * owns no probe into the system-under-test's data plane, so every guide is an
 * instruction sheet (what to check on the SUT side after the press), never a
 * fabricated scan result. The mode truth is the pinned snapshot only — a missing
 * or corrupt snapshot yields the honest absence (null), never a guessed mode.
 * <p>Content-language rule: every user-visible sentence is emitted as a keyed
 * contract (stable message_key + English fallback + positional params) so the
 * station renders it in the reader's language through the shared message
 * resolver; the English text stays as the dictionary-gap fallback, never the
 * primary screen copy for Chinese sessions.
 */
class PerfResidualGuideTest {

    private final PerfResidualGuide guide = new PerfResidualGuide();

    /** HEADER_MARK runs: the guide names the single station-wide mark header and
     *  asks for a trace search on the SUT side (sampling verification, count and
     *  spot-check), with the boundary note that only the SUT side holds the data. */
    @Test
    void headerMarkModeYieldsSamplingVerificationGuide() {
        Map<String, Object> out = guide.build("HEADER_MARK", null);

        assertThat(out).isNotNull();
        assertThat(out.get("mode")).isEqualTo("HEADER_MARK");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sections = (List<Map<String, Object>>) out.get("sections");
        assertThat(sections).isNotEmpty();
        String text = String.valueOf(sections);
        assertThat(text).contains("X-Load-Test");
        assertThat(out.get("boundaryNote")).isNotNull();
    }

    /** NS_ACCOUNT run bound to a dataset whose columns carry account-shaped
     *  names: the recycle list names the dataset, the account columns found and
     *  the row count so the operator knows exactly which pool to retire. */
    @Test
    void nsAccountModeWithBoundDatasetNamesAccountColumnsAndRowCount() {
        Map<String, Object> dataset = Map.of(
                "name", "账号池A",
                "columns_json", "[\"username\",\"password\",\"userId\"]",
                "row_count", 300);

        Map<String, Object> out = guide.build("NS_ACCOUNT", dataset);

        assertThat(out).isNotNull();
        assertThat(out.get("mode")).isEqualTo("NS_ACCOUNT");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sections = (List<Map<String, Object>>) out.get("sections");
        String text = String.valueOf(sections);
        assertThat(text).contains("账号池A");
        assertThat(text).contains("username");
        assertThat(text).contains("300");
    }

    /** NS_ACCOUNT run with no dataset bound at launch (or the ledger row since
     *  deleted): the guide honestly degrades — it still says an account recycle
     *  pass is due, but names that no pool was pinned so no list can be drawn. */
    @Test
    void nsAccountModeWithoutDatasetDegradesHonestly() {
        Map<String, Object> out = guide.build("NS_ACCOUNT", null);

        assertThat(out).isNotNull();
        assertThat(out.get("mode")).isEqualTo("NS_ACCOUNT");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sections = (List<Map<String, Object>>) out.get("sections");
        String text = String.valueOf(sections);
        assertThat(text).contains("binds no load-test dataset");
    }

    /** SHADOW_TABLE runs: the guide is a shadow-table counting instruction sheet;
     *  the boundary note states the data-plane isolation lives on the SUT side —
     *  the platform never claims it counted the shadow tables itself. */
    @Test
    void shadowTableModeYieldsCountingGuideWithHonestBoundary() {
        Map<String, Object> out = guide.build("SHADOW_TABLE", null);

        assertThat(out).isNotNull();
        assertThat(out.get("mode")).isEqualTo("SHADOW_TABLE");
        assertThat(String.valueOf(out.get("sections"))).contains("Shadow table");
        assertThat(String.valueOf(out.get("boundaryNote"))).contains("system under test");
    }

    /** Not declared at launch (null isolationMode): no guide is attached — the
     *  honest absence, never a default-mode guide invented after the fact. */
    @Test
    void undeclaredIsolationYieldsHonestAbsence() {
        assertThat(guide.build(null, null)).isNull();
        assertThat(guide.build("", null)).isNull();
    }

    /** A mode spelling outside the single-source roster (legacy row / tampered
     *  snapshot): no guide is invented — the roster decides, never a prefix match
     *  or a closest-guess branch. */
    @Test
    void unknownModeSpellingOutsideTheRosterYieldsNoGuide() {
        Map<String, Object> out = guide.build("MAGIC_MODE", null);

        assertThat(out).isNull();
    }

    /** Every user-visible sentence (section titles, items, boundary notes) must
     *  carry the keyed render contract: a stable message_key, the English
     *  fallback msg and a positional params list — the page-side resolver turns
     *  the key into the reader's language and only falls back to the raw
     *  sentence when the dictionary row is missing. */
    @Test
    void allModesEmitKeyedSentencesForEveryVisibleString() {
        for (String mode : List.of("HEADER_MARK", "SHADOW_TABLE")) {
            Map<String, Object> out = guide.build(mode, null);
            assertKeyedSentence(out.get("boundaryNote"));
            for (Object rawSection : castList(out.get("sections"))) {
                Map<String, Object> section = castMap(rawSection);
                assertKeyedSentence(section.get("title"));
                for (Object item : castList(section.get("items"))) {
                    assertKeyedSentence(item);
                }
            }
        }
        Map<String, Object> nsBound = guide.build("NS_ACCOUNT", Map.of(
                "name", "poolB", "columns_json", "[\"username\"]", "row_count", 7));
        Map<String, Object> nsUnbound = guide.build("NS_ACCOUNT", null);
        for (Map<String, Object> out : List.of(nsBound, nsUnbound)) {
            assertKeyedSentence(out.get("boundaryNote"));
            for (Object rawSection : castList(out.get("sections"))) {
                Map<String, Object> section = castMap(rawSection);
                assertKeyedSentence(section.get("title"));
                for (Object item : castList(section.get("items"))) {
                    assertKeyedSentence(item);
                }
            }
        }
    }

    /** The header sentence must pass the mark header itself as a positional
     *  param, and the boundary sentence too — the rendered locale copy embeds
     *  the technical header through params, so the literal never drifts. */
    @Test
    void headerMarkSentencesCarryTheMarkHeaderAsParam() {
        Map<String, Object> out = guide.build("HEADER_MARK", null);
        List<Object> sections = castList(out.get("sections"));
        Map<String, Object> firstItem = castMap(castList(
                castMap(sections.get(0)).get("items")).get(0));

        assertThat(firstItem.get("message_key")).isEqualTo("perf.residual.headerMark.item1");
        assertThat(castList(firstItem.get("params"))).contains("X-Load-Test: 1");
        assertThat(castMap(out.get("boundaryNote")).get("message_key"))
                .isEqualTo("perf.residual.headerMark.boundary");
    }

    /** The bound-dataset row names the pinned dataset, count and joined
     *  account-column list through params; the empty-column case routes the
     *  fallback phrase as a nested label key instead of embedding English. */
    @Test
    void nsAccountParamsNameDatasetCountAndColumns() {
        Map<String, Object> dataset = Map.of(
                "name", "poolC", "columns_json", "[\"username\",\"password\",\"mobile\"]",
                "row_count", 42);
        Map<String, Object> out = guide.build("NS_ACCOUNT", dataset);
        Map<String, Object> section = castMap(castList(out.get("sections")).get(0));
        Map<String, Object> item1 = castMap(castList(section.get("items")).get(0));

        assertThat(item1.get("message_key")).isEqualTo("perf.residual.nsAccount.item1");
        assertThat(castList(item1.get("params"))).containsExactly("poolC", 42, "username, mobile");

        Map<String, Object> noColumn = guide.build("NS_ACCOUNT", Map.of(
                "name", "poolD", "columns_json", "[\"id\",\"amount\"]", "row_count", 9));
        Map<String, Object> noColumnItem = castMap(castList(
                castMap(castList(noColumn.get("sections")).get(0)).get("items")).get(0));
        @SuppressWarnings("unchecked")
        Map<String, Object> labelParam = (Map<String, Object>) castList(noColumnItem.get("params")).get(2);
        assertThat(labelParam.get("key")).isEqualTo("errors.perf.residual.nsAccount.noColumns");
    }

    /** Boundary keys are mode-scoped so each locale row can phrase its own
     *  honesty note, and the degrade branch keeps its own sentence family. */
    @Test
    void boundaryAndDegradeKeysFollowTheModeBranch() {
        assertThat(castMap(guide.build("NS_ACCOUNT", null).get("boundaryNote")).get("message_key"))
                .isEqualTo("perf.residual.nsAccount.boundary");
        assertThat(castMap(guide.build("SHADOW_TABLE", null).get("boundaryNote")).get("message_key"))
                .isEqualTo("perf.residual.shadowTable.boundary");

        Map<String, Object> nsUnbound = guide.build("NS_ACCOUNT", null);
        Map<String, Object> unboundSection = castMap(castList(nsUnbound.get("sections")).get(0));
        Map<String, Object> unboundItem1 = castMap(castList(unboundSection.get("items")).get(0));
        assertThat(unboundItem1.get("message_key")).isEqualTo("perf.residual.nsAccountUnbound.item1");
    }

    private static void assertKeyedSentence(Object raw) {
        assertThat(raw).isInstanceOf(Map.class);
        Map<String, Object> sentence = castMap(raw);
        assertThat(String.valueOf(sentence.get("message_key")))
                .as("stable sentence key")
                .isNotBlank()
                .startsWith("perf.residual.");
        assertThat(String.valueOf(sentence.get("msg")))
                .as("English fallback stays readable")
                .isNotBlank();
        assertThat(sentence.get("params")).as("positional params list").isInstanceOf(List.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object raw) {
        return (Map<String, Object>) raw;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> castList(Object raw) {
        return (List<Object>) raw;
    }
}
