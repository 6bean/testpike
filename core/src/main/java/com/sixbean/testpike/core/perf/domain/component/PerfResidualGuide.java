package com.sixbean.testpike.core.perf.domain.component;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Residual-cleanup guide generator (GB-4, ): turns the launch-pinned isolation
 * declaration of a perf run into a per-mode cleanup instruction sheet on the report
 * face. The platform holds no probe right over the system-under-test's data plane,
 * so every guide is an action list for the SUT side (count / sample-verify /
 * recycle), never a fabricated scan result — the boundary note states this once
 * per guide so readers never mistake the sheet for executed evidence.
 * <p>Pure function over the pinned snapshot values plus the dataset ledger row:
 * no DB access here (the report assembly supplies the row), no new judgment
 * spectrum (the mode string is consumed exactly as pinned, the roster comes from
 * {@link PerfAccessGate#ISOLATION_MODES} — the single source the launch gate used).
 */
@Component
public final class PerfResidualGuide {

    /**
     * Column-name facets that mark an account pool: the recycle list names the
     * identity-shaped columns so the operator knows which credentials to retire.
     * A display heuristic owned by this guide only — not an authorization or
     * masking spectrum (those stay on DesensitizeUtils, single source).
     */
    private static final List<String> ACCOUNT_NAME_MARKERS =
            List.of("account", "username", "user", "login", "mobile", "phone", "email");

    /** The station-wide load-test mark header (both engines emit the same name). */
    private static final String MARK_HEADER = "X-Load-Test: 1";

    /**
     * Build the guide for one run. Returns null (honest absence) when the
     * isolation mode was never declared, is blank, or falls outside the roster —
     * the guide is never invented for an undeclared run.
     *
     * @param isolationMode pinned snapshot value (null = not declared)
     * @param datasetRow    the pinned dataset's ledger row
     *                      (name / columns_json / row_count), null when no pool
     *                      was bound or the ledger row is gone
     */
    public Map<String, Object> build(String isolationMode, Map<String, Object> datasetRow) {
        if (isolationMode == null || isolationMode.isBlank()
                || !PerfAccessGate.ISOLATION_MODES.contains(isolationMode)) {
            return null;
        }
        Map<String, Object> out = new HashMap<>();
        out.put("mode", isolationMode);
        switch (isolationMode) {
            case "HEADER_MARK" -> {
                out.put("sections", List.of(section("perf.residual.headerMark.title",
                        "Marked data sampling verification guide",
                        List.of(
                                sentence("perf.residual.headerMark.item1",
                                        "Filter the requests produced by this run in the access logs or database records of the "
                                                + "system under test, selecting on the mark header \"" + MARK_HEADER + "\".",
                                        List.of(MARK_HEADER)),
                                sentence("perf.residual.headerMark.item2",
                                        "Sample-verify where the matched write operations landed and how many rows they touched, "
                                                + "confirming marked traffic never mixed into production business data."),
                                sentence("perf.residual.headerMark.item3",
                                        "Clean the residual data left by marked traffic (logs, messages, temporary records) "
                                                + "according to the verification results.")))));
                out.put("boundaryNote", sentence("perf.residual.headerMark.boundary",
                        "Mark isolation relies on the system under test recognizing and "
                                + "honoring the " + MARK_HEADER + " header; the platform does not probe the tested "
                                + "database -- this is a cleanup guide, not an executed verification result.",
                        List.of(MARK_HEADER)));
            }
            case "NS_ACCOUNT" -> {
                List<Map<String, Object>> sections = new ArrayList<>();
                if (datasetRow == null) {
                    sections.add(section("perf.residual.nsAccount.title", "Account recycle checklist", List.of(
                            sentence("perf.residual.nsAccountUnbound.item1",
                                    "This run binds no load-test dataset (or its ledger row has been deleted), "
                                            + "so a recycle list cannot be generated automatically."),
                            sentence("perf.residual.nsAccountUnbound.item2",
                                    "Recycle the accounts from the source actually used: unregister the accounts, "
                                            + "roll back password and profile changes, and clean the business data "
                                            + "held under each account."))));
                } else {
                    String name = String.valueOf(datasetRow.get("name"));
                    List<String> accountColumns = accountColumnsOf(datasetRow.get("columns_json"));
                    Object rowCount = datasetRow.get("row_count");
                    // The empty-columns case is itself display copy: route it as a nested
                    // label key so the resolver renders the fallback phrase in the
                    // reader's language instead of embedding English in the param.
                    Object columnsParam = accountColumns.isEmpty()
                            ? Map.of("key", "errors.perf.residual.nsAccount.noColumns")
                            : String.join(", ", accountColumns);
                    sections.add(section("perf.residual.nsAccount.title", "Account recycle checklist", List.of(
                            sentence("perf.residual.nsAccount.item1",
                                    "This run binds dataset \"" + name + "\" with " + rowCount
                                            + " rows; account-shaped columns: " + (accountColumns.isEmpty()
                                            ? "no account-shaped column names detected, recycle the whole account pool"
                                            : String.join(", ", accountColumns)) + ".",
                                    List.of(name, rowCount, columnsParam)),
                            sentence("perf.residual.nsAccount.item2",
                                    "Recycle the load-test accounts row by row: remove the registration, "
                                            + "roll back passwords and profile changes, and clean the business records "
                                            + "held under each account."),
                            sentence("perf.residual.nsAccount.item3",
                                    "After recycling, the total account count should be back at the pre-test baseline."))));
                }
                out.put("boundaryNote", sentence("perf.residual.nsAccount.boundary",
                        "Namespace account isolation must be in place on the system under test side; "
                                + "the platform never logs into the tested system to run the recycling -- this "
                                + "checklist and its counts come from the dataset ledger."));
                out.put("sections", sections);
            }
            default -> {
                out.put("sections", List.of(section("perf.residual.shadowTable.title",
                        "Shadow table residual counting guide",
                        List.of(
                                sentence("perf.residual.shadowTable.item1",
                                        "Ask the team behind the system under test (or a DBA) to count the shadow table "
                                                + "writes and residual batches inside this run's time window."),
                                sentence("perf.residual.shadowTable.item2",
                                        "Clean or archive the shadow table data per the retention policy, and confirm the "
                                                + "production tables keep the same row counts before and after the run."),
                                sentence("perf.residual.shadowTable.item3",
                                        "Record the counts back into this run's report disposition notes as evidence that "
                                                + "the data-plane isolation held.")))));
                out.put("boundaryNote", sentence("perf.residual.shadowTable.boundary",
                        "Shadow table isolation must be in place on the system under test "
                                + "side; the platform does not probe the tested database -- this is a counting and "
                                + "cleanup guide, not an executed scan result."));
            }
        }
        return out;
    }

    /** Account-shaped column names from the ledger's columns_json text (best-effort
     *  parse: unreadable payload simply yields no names, never blocks the guide). */
    private List<String> accountColumnsOf(Object rawColumns) {
        List<String> names = new ArrayList<>();
        if (rawColumns == null) {
            return names;
        }
        String text = String.valueOf(rawColumns);
        for (String token : text.split("[\\[\\]\",]")) {
            String col = token.trim();
            if (col.isEmpty()) {
                continue;
            }
            String folded = col.toLowerCase(Locale.ROOT).replace('_', '-');
            if (ACCOUNT_NAME_MARKERS.stream().anyMatch(folded::contains)) {
                names.add(col);
            }
        }
        return names;
    }

    /** One user-visible sentence as the keyed render contract: stable
     *  message_key + English fallback msg + positional params (empty when the
     *  sentence is static). The station resolver prefers the locale row and only
     *  falls back to the raw sentence when the dictionary row is missing. */
    private Map<String, Object> sentence(String messageKey, String enMessage) {
        return sentence(messageKey, enMessage, List.of());
    }

    private Map<String, Object> sentence(String messageKey, String enMessage, List<?> params) {
        Map<String, Object> one = new HashMap<>();
        one.put("message_key", messageKey);
        one.put("msg", enMessage);
        one.put("params", List.copyOf(params));
        return one;
    }

    private Map<String, Object> section(String titleKey, String enTitle, List<Map<String, Object>> items) {
        Map<String, Object> one = new HashMap<>();
        one.put("title", sentence(titleKey, enTitle));
        one.put("items", items);
        return one;
    }
}
