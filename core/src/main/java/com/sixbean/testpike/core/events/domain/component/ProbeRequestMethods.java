package com.sixbean.testpike.core.events.domain.component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Single source for the accepted probe request shapes.
 *
 * <p>Three doors ask the same question - which verbs a probe may use, and how
 * the request body travels with them: the vault "test now" door, the login
 * state "test now" door and the keep-alive send path. The family therefore
 * lives here once; a second copy would drift the moment a verb is added.
 *
 * <p>GET never carries a body (protocol semantics), so a stored or typed
 * template is dropped for it instead of being sent. Body-carrying rounds
 * default their {@code Content-Type} to JSON; an explicitly assembled header
 * of the same name wins.
 */
public final class ProbeRequestMethods {

    /** Accepted verbs, in menu order; every door and the UI dropdown read this list. */
    public static final List<String> SUPPORTED = List.of("GET", "POST", "PUT");

    /** Membership view of the same family, for callers that only need a contains check. */
    public static final java.util.Set<String> SUPPORTED_SET = Set.copyOf(SUPPORTED);

    /** Verbs whose repeated dispatch changes state on the target. */
    private static final Set<String> NON_IDEMPOTENT = Set.of("POST", "PUT");

    private ProbeRequestMethods() {
    }

    /** Human label of the accepted family, for refusal wording and the trail. */
    public static String labels() {
        return String.join(" / ", SUPPORTED);
    }

    /** Blank answers the caller's historical default; otherwise trimmed and upper-cased. */
    public static String normalize(String method, String fallback) {
        if (method == null || method.isBlank()) {
            return fallback;
        }
        return method.strip().toUpperCase(Locale.ROOT);
    }

    /** True for a verb this platform is allowed to send. */
    public static boolean supports(String verb) {
        return verb != null && SUPPORTED.contains(verb);
    }

    /** GET is the only verb that never carries a body. */
    public static boolean carriesBody(String verb) {
        return !"GET".equals(verb);
    }

    /** False for POST/PUT: a repeated dispatch is a visible side effect on the target. */
    public static boolean idempotent(String verb) {
        return !NON_IDEMPOTENT.contains(verb);
    }

    /** Body-carrying rounds default to JSON unless an assembled header already names one. */
    public static void applyBodyDefaults(String verb, Map<String, String> headers) {
        if (!carriesBody(verb)) {
            return;
        }
        boolean declared = headers.keySet().stream()
                .anyMatch(name -> "content-type".equalsIgnoreCase(name));
        if (!declared) {
            headers.put("Content-Type", "application/json");
        }
    }
}
