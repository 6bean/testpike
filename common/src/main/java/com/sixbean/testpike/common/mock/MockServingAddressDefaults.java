package com.sixbean.testpike.common.mock;

/**
 * Single-source resolution of the mock serving public base URL.
 * <p>The seeded factory literal (V231) freezes port 18086, while an
 * installation may bind the mock traffic plane to its own port
 * (MOCK_SERVER_TRAFFIC_PORT in the install env — non-default slots, custom
 * deployments). That made serving URLs point at a dead address on any
 * install whose plane port differs from the frozen literal.
 * <p>Rule: a stored value still equal to the factory literal counts as
 * "uncustomized" and follows this installation's traffic port, so the port
 * has exactly one live source (the install env). An operator-customized
 * value (reverse proxy, domain, explicit host) always passes through
 * verbatim, and a blank value stays blank — the admin bridge must forward
 * the honest blank, never fabricate a host.
 * <p>Both consumers (core binding resolver, admin serving-url bridge) call
 * this one gate; red line 6 forbids a second copy of the derivation.
 */
public final class MockServingAddressDefaults {

    /** Factory-seeded literal from V231 — the only value treated as uncustomized. */
    public static final String FACTORY_PUBLIC_BASE_URL = "http://localhost:18086";
    /** Install env key that owns the real traffic plane port (slot_topology). */
    public static final String TRAFFIC_PORT_ENV = "MOCK_SERVER_TRAFFIC_PORT";

    private MockServingAddressDefaults() {
    }

    /** Live resolution against the current process environment. */
    public static String publicBaseUrl(String configured) {
        return publicBaseUrl(configured, System.getenv(TRAFFIC_PORT_ENV));
    }

    /** Pure overload (explicit port source keeps the rule testable per slot). */
    public static String publicBaseUrl(String configured, String envTrafficPort) {
        String value = configured == null ? "" : configured.trim();
        if (!FACTORY_PUBLIC_BASE_URL.equals(value)) {
            // customized or blank — verbatim, the blank is an honest gap
            return value;
        }
        String port = envTrafficPort == null ? "" : envTrafficPort.trim();
        if (port.matches("\\d{1,5}")) {
            int parsed = Integer.parseInt(port);
            if (parsed >= 1 && parsed <= 65535) {
                return "http://localhost:" + parsed;
            }
        }
        return FACTORY_PUBLIC_BASE_URL;
    }
}
