package com.sixbean.testpike.core.mock.domain.component;

import java.util.ArrayList;
import java.util.List;

/**
 * What still holds a Mock space open, counted per reference family by the one
 * reference gate both the manual retire/delete edges and the expiry sweep ask.
 *
 * <p>The counts travel as positional values of the refusal keyed sentence, so
 * the localized wording can name every family even when one of them is zero;
 * {@link #blockerLines()} keeps the plain English lines for audit rows and the
 * owner notice, which are written by the sweep (not part of the error
 * contract).
 *
 * @param openRecordings recording boxes still in status recording
 * @param boundCases live test cases naming the space as their mock scope
 * @param enabledSuites active regression suites naming the space as their mock scope
 */
public record MockSpaceReferences(int openRecordings, int boundCases, int enabledSuites) {

    /** True when at least one family still references the space. */
    public boolean blocking() {
        return openRecordings > 0 || boundCases > 0 || enabledSuites > 0;
    }

    /** Plain English blocker lines (empty when nothing blocks). */
    public List<String> blockerLines() {
        List<String> lines = new ArrayList<>();
        if (openRecordings > 0) {
            lines.add(openRecordings + " open recording box(es) are still capturing traffic - seal them "
                    + "first on " + MockRuntimeRefusals.RECORDING_ENTRY);
        }
        if (boundCases > 0) {
            lines.add(boundCases + " case assertion(s) are bound to this space's simulation - unbind "
                    + "them or point them at another space first");
        }
        if (enabledSuites > 0) {
            lines.add(enabledSuites + " enabled regression suite(s) run against this space - unbind them "
                    + "or disable the suites first");
        }
        return lines;
    }

    /** Semicolon-joined blocker lines (audit and notice body). */
    public String summary() {
        return String.join("; ", blockerLines());
    }
}
