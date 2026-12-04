package com.sixbean.testpike.core.spec.domain.component;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Shared helpers for the request-material parsers (HAR / curl / Postman).
 * Single source for URL splitting, host extraction and browser-header noise
 * filtering so all three formats fold the same way into draft endpoints.
 */
public final class MaterialParsingSupport {

    /** Headers recorded by every browser/session capture; never contract-shaped parameters. */
    private static final Set<String> NOISE_HEADERS = Set.of(
            "accept", "accept-encoding", "accept-language", "user-agent", "cookie",
            "host", "content-length", "connection", "referer", "origin", "sec-ch-ua",
            "sec-ch-ua-mobile", "sec-ch-ua-platform", "sec-fetch-mode", "sec-fetch-site",
            "sec-fetch-dest", "cache-control", "pragma", "upgrade-insecure-requests", "dnt");

    private MaterialParsingSupport() {
    }

    public static boolean isNoiseHeader(String name) {
        if (name == null || name.isBlank() || name.startsWith(":")) {
            return true;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        return NOISE_HEADERS.contains(lower) || lower.startsWith("sec-");
    }

    /** Path portion of any URL-ish string: scheme/host/fragment/query stripped, leading / kept. */
    public static String pathOf(String url) {
        String s = url.trim();
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            int pathStart = s.indexOf('/', scheme + 3);
            s = pathStart < 0 ? "/" : s.substring(pathStart);
        }
        int hash = s.indexOf('#');
        if (hash >= 0) {
            s = s.substring(0, hash);
        }
        int q = s.indexOf('?');
        if (q >= 0) {
            s = s.substring(0, q);
        }
        if (s.isEmpty()) {
            s = "/";
        }
        if (!s.startsWith("/")) {
            s = "/" + s;
        }
        return s;
    }

    /** Raw query string after the first '?' (no leading '?'), empty when absent. */
    public static String queryOf(String url) {
        String s = url.trim();
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            int pathStart = s.indexOf('/', scheme + 3);
            s = pathStart < 0 ? "" : s.substring(pathStart);
        }
        int hash = s.indexOf('#');
        if (hash >= 0) {
            s = s.substring(0, hash);
        }
        int q = s.indexOf('?');
        return q < 0 ? "" : s.substring(q + 1);
    }

    /** Host (authority without port) of an absolute URL, null when not absolute. */
    public static String hostOf(String url) {
        try {
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            if (host == null) {
                int scheme = url.indexOf("://");
                if (scheme < 0) {
                    return null;
                }
                String rest = url.substring(scheme + 3);
                int end = rest.length();
                for (int i = 0; i < rest.length(); i++) {
                    char c = rest.charAt(i);
                    if (c == '/' || c == '?' || c == '#') {
                        end = i;
                        break;
                    }
                }
                host = rest.substring(0, end);
            }
            int colon = host.indexOf('@');
            if (colon >= 0) {
                host = host.substring(colon + 1);
            }
            int port = host.indexOf(':');
            return port >= 0 ? host.substring(0, port) : host;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static JSONObject readJson(String content, String expectedHint) {
        Object tree;
        try {
            tree = JSON.parse(content);
        } catch (RuntimeException e) {
            throw new ServiceException("Material import expects a valid JSON document ("
                    + expectedHint + "); the payload could not be parsed as JSON. "
                    + "Re-export the capture from its source tool, then retry from the"
                    + " material import dialog.",
                    BizErrorCode.VALIDATION_ERROR);
        }
        if (!(tree instanceof JSONObject object)) {
            throw new ServiceException("Material import expects a JSON object at the top level ("
                    + expectedHint + "); re-export the capture as a JSON object and retry from"
                    + " the material import dialog.", BizErrorCode.VALIDATION_ERROR);
        }
        return object;
    }

    /** Adds "a=1&b=2" style query pairs as query parameters on the draft key. */
    public static void addQueryPairs(MaterialEndpointAccumulator acc, String key, String query) {
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (pair.isBlank()) {
                continue;
            }
            acc.addParameter(key, new ApiParameter(eq < 0 ? pair : pair.substring(0, eq),
                    "query", false, "string", null,
                    eq < 0 ? "" : pair.substring(eq + 1)));
        }
    }

    /** Refusal for an unparsable or empty material: names the accepted formats and the fix path. */
    public static ServiceException refuse(String detail) {
        return new ServiceException(detail + " Supported material sources: HAR export from "
                + "Chrome/Edge DevTools (Network > export HAR), a single curl command, or a "
                + "Postman v2.1 collection export. Re-export the file and retry from the"
                + " material import dialog.",
                BizErrorCode.VALIDATION_ERROR);
    }
}
