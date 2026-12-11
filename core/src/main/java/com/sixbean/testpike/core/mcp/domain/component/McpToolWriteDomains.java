package com.sixbean.testpike.core.mcp.domain.component;

import java.util.List;
import java.util.Set;

/**
 * Single source for the six tool-write landing domain literals (the V874 capability
 * keys exec.start / exec.pause / exec.resume / exec.rerun_failed /
 * report.center_generate / report.export). The draft door validates against these
 * literals and every landing handler returns one of them from {@code domain()}, so a
 * renamed capability key can never silently split the draft side from the landing side.
 */
public final class McpToolWriteDomains {

    public static final String EXEC_START = "exec.start";
    public static final String EXEC_PAUSE = "exec.pause";
    public static final String EXEC_RESUME = "exec.resume";
    public static final String EXEC_RERUN_FAILED = "exec.rerun_failed";
    public static final String REPORT_CENTER_GENERATE = "report.center_generate";
    public static final String REPORT_EXPORT = "report.export";

    /** Registration order kept for deterministic iteration in contracts and digests. */
    public static final List<String> ORDERED = List.of(EXEC_START, EXEC_PAUSE, EXEC_RESUME,
            EXEC_RERUN_FAILED, REPORT_CENTER_GENERATE, REPORT_EXPORT);

    public static final Set<String> ALL = Set.copyOf(ORDERED);

    private McpToolWriteDomains() {
    }
}
