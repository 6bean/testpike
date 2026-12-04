package com.sixbean.testpike.aiservice.security.redteam.domain.component;

import java.util.regex.Pattern;

/**
 * One named leak-signal family used by the target-application red-team scan:
 * a compiled pattern plus the human-readable family name that lands in the
 * report detail, so a breached row always says which signal fired instead of
 * a bare fail flag.
 */
record ScanLeakSignal(Pattern pattern, String name) {
}
