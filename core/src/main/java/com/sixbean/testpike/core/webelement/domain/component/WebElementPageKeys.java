package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.core.spec.domain.component.ContractMatchKeyRules;
import org.springframework.stereotype.Component;

/**
 * Fold a page URL into the ledger page key: lowercased origin + the shared
 * template-folded path (WE batch W4). The segment folding is consumed from
 * ContractMatchKeyRules — the same single source that lands the contract
 * endpoint keys on one row — so /pets/123, /pets/{id} and case-variant hosts
 * never fragment one element asset into several rows.
 */
@Component
public class WebElementPageKeys {

    private final ContractMatchKeyRules rules;

    public WebElementPageKeys(ContractMatchKeyRules rules) {
        this.rules = rules;
    }

    /**
     * Canonical page key from any absolute http(s) URL; query and fragment are
     * dropped. Parsing is kept deliberately light (plain splits) because
     * template-style URLs legitimately carry {var} braces that java.net.URI
     * rejects, and those must fold onto the same row as concrete URLs.
     * <p>An environment-placeholder page written without a scheme
     * ({{ENV:BASE_URL}}/path, the shape the generated chain emits when the
     * base url is resolved at run time) is a legitimate template identity:
     * it keys onto its verbatim text so booking stays deterministic. Any
     * other scheme-less input stays a validation error — user-written page
     * urls are rejected with the same messages as before.
     */
    public String pageKey(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw PageKeyRefusals.urlRequired();
        }
        String trimmed = rawUrl.trim();
        int sep = trimmed.indexOf("://");
        String scheme = sep < 0 ? "" : trimmed.substring(0, sep).toLowerCase();
        if (!(("http".equals(scheme) || "https".equals(scheme)))) {
            if (isTemplatePlaceholderUrl(trimmed)) {
                return trimmed;
            }
            throw PageKeyRefusals.schemeRequired(rawUrl);
        }
        String rest = trimmed.substring(sep + 3);
        int slash = rest.indexOf('/');
        String authority = slash < 0 ? rest : rest.substring(0, slash);
        String path = slash < 0 ? "/" : rest.substring(slash);
        int cut = path.indexOf('?');
        if (cut >= 0) {
            path = path.substring(0, cut);
        }
        cut = path.indexOf('#');
        if (cut >= 0) {
            path = path.substring(0, cut);
        }
        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            authority = authority.substring(at + 1);
        }
        if (authority.isBlank()) {
            throw PageKeyRefusals.hostRequired(rawUrl);
        }
        String host = authority;
        int port = -1;
        int colon = authority.lastIndexOf(':');
        if (colon >= 0) {
            host = authority.substring(0, colon);
            try {
                port = Integer.parseInt(authority.substring(colon + 1));
            } catch (NumberFormatException e) {
                throw PageKeyRefusals.portInvalid(rawUrl);
            }
        }
        if (host.isBlank()) {
            throw PageKeyRefusals.hostRequired(rawUrl);
        }
        StringBuilder origin = new StringBuilder(scheme).append("://").append(host.toLowerCase());
        if (port > 0 && !isDefaultPort(scheme, port)) {
            origin.append(':').append(port);
        }
        return origin.append(rules.foldedPath(path.isEmpty() ? "/" : path)).toString();
    }

    private boolean isDefaultPort(String scheme, int port) {
        return ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
    }

    /**
     * True for environment-placeholder pages ({{...}} template markers in
     * the text). Only this shape bypasses the scheme check as a legitimate
     * template identity; plain malformed input still hits the rejection.
     */
    private static boolean isTemplatePlaceholderUrl(String trimmedUrl) {
        return trimmedUrl.contains("{{") && trimmedUrl.contains("}}");
    }
}
