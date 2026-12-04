package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Single-source document walk for inline locator steps (WE batch, R40).
 * Two consumers ride it: the save-door candidate registration
 * {@link WebElementGeneratedCandidateLedger} and the S6 census scanner
 * {@link WebElementCensusScanner}. Page attribution = the nearest preceding
 * resolvable goto url in document order (branches inherit the current page);
 * a templated url without an http(s) scheme has no honest page, so its steps
 * land in the unattributed bucket — counted, never guessed.
 */
public final class WebElementInlineAnchorWalk {

    private WebElementInlineAnchorWalk() {
    }

    public static WebElementAnchorWalkResult walk(JsonNode root) {
        LinkedHashMap<String, List<JsonNode>> byPage = new LinkedHashMap<>();
        List<JsonNode> unattributed = new ArrayList<>();
        String pageAfterSetup = collect(root.path("setup"), null, byPage, unattributed);
        collect(root.path("steps"), pageAfterSetup, byPage, unattributed);
        return new WebElementAnchorWalkResult(byPage, unattributed);
    }

    /** True when a step carries at least one locator-dialect anchor. */
    public static boolean hasInlineAnchor(JsonNode step) {
        return step.path("target").isObject()
                && !WebElementSurveyCollector.anchorsOf(step).isEmpty();
    }

    /** Returns the page still current after this block (document order). */
    private static String collect(JsonNode steps, String pageUrl,
                                  LinkedHashMap<String, List<JsonNode>> byPage,
                                  List<JsonNode> unattributed) {
        if (!steps.isArray()) {
            return pageUrl;
        }
        String current = pageUrl;
        for (JsonNode step : steps) {
            JsonNode target = step.path("target");
            if ("goto".equals(step.path("action").asText(""))) {
                String url = target.path("url").asText("").trim();
                current = hasHttpScheme(url) ? url : null;
                continue;
            }
            if (hasInlineAnchor(step)) {
                if (current != null) {
                    byPage.computeIfAbsent(current, k -> new ArrayList<>()).add(step);
                } else {
                    unattributed.add(step);
                }
            }
            collect(step.path("steps"), current, byPage, unattributed);
            collect(step.path("elseSteps"), current, byPage, unattributed);
        }
        return current;
    }

    /**
     * First resolvable http(s) goto url in document order (setup before
     * steps, branches in place). The requirement-linked prototype booking
     * door needs the script's own page even when no step carries an inline
     * anchor; a script whose only navigations are {var} templates without a
     * scheme honestly answers null — no guessed attribution.
     */
    public static String firstGotoUrl(JsonNode root) {
        String fromSetup = scanGoto(root.path("setup"));
        return fromSetup != null ? fromSetup : scanGoto(root.path("steps"));
    }

    /** Depth-first goto scan over one step block (branches included). */
    private static String scanGoto(JsonNode steps) {
        if (!steps.isArray()) {
            return null;
        }
        for (JsonNode step : steps) {
            if ("goto".equals(step.path("action").asText(""))) {
                String url = step.path("target").path("url").asText("").trim();
                if (hasHttpScheme(url)) {
                    return url;
                }
                continue;
            }
            String nested = scanGoto(step.path("steps"));
            if (nested != null) {
                return nested;
            }
            nested = scanGoto(step.path("elseSteps"));
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    /** Scheme check mirroring the ledger page-key door without throwing. */
    private static boolean hasHttpScheme(String url) {
        int sep = url.indexOf("://");
        if (sep <= 0) {
            return false;
        }
        String scheme = url.substring(0, sep).toLowerCase();
        return "http".equals(scheme) || "https".equals(scheme);
    }

    /**
     * First goto url verbatim in document order, preferring the target.url
     * dialect and falling back to the step-level url the generated chain
     * writes. Unlike {@link #firstGotoUrl} no http(s) scheme is required:
     * environment placeholders ({{ENV:BASE_URL}}/...) come back as written,
     * which the requirement-linked booking door folds into the page key.
     * Attribution semantics of walk/collect stay untouched — census and the
     * generated-candidate ledger never see this door.
     */
    public static String firstGotoTargetVerbatim(JsonNode root) {
        String fromSetup = scanGotoVerbatim(root.path("setup"));
        return fromSetup != null ? fromSetup : scanGotoVerbatim(root.path("steps"));
    }

    /** Depth-first goto scan returning the url text as written. */
    private static String scanGotoVerbatim(JsonNode steps) {
        if (!steps.isArray()) {
            return null;
        }
        for (JsonNode step : steps) {
            if ("goto".equals(step.path("action").asText(""))) {
                String url = step.path("target").path("url").asText("").trim();
                if (url.isEmpty()) {
                    url = step.path("url").asText("").trim();
                }
                if (!url.isEmpty()) {
                    return url;
                }
                continue;
            }
            String nested = scanGotoVerbatim(step.path("steps"));
            if (nested != null) {
                return nested;
            }
            nested = scanGotoVerbatim(step.path("elseSteps"));
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }
}
