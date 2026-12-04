package com.sixbean.testpike.core.spec.domain.component;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Postman collection v2.1 export to draft endpoints.
 * <p>Folders are walked recursively; collection variables resolve {{name}}
 * placeholders inside raw URLs so hosts and paths fold the same way as HAR and
 * curl captures; Postman's :name path variables and unresolved {{tokens}}
 * both collapse onto the shared {var} wildcard key.
 */
@Component
public class PostmanCollectionParser {

    private final ContractMatchKeyRules rules;

    public PostmanCollectionParser(ContractMatchKeyRules rules) {
        this.rules = rules;
    }

    public ParsedApiSpec parse(String content) {
        JSONObject root = MaterialParsingSupport.readJson(content,
                "Postman v2.1 collection with info and item");
        JSONObject info = root.getJSONObject("info");
        JSONArray items = root.getJSONArray("item");
        if (info == null || items == null || items.isEmpty()) {
            throw MaterialParsingSupport.refuse(
                    "The document is not a Postman collection (info/item sections missing).");
        }
        Map<String, String> variables = readVariables(root.getJSONArray("variable"));
        MaterialEndpointAccumulator acc = new MaterialEndpointAccumulator();
        walk(items, variables, acc);
        if (acc.size() == 0) {
            throw MaterialParsingSupport.refuse(
                    "The Postman collection contains no requests to import.");
        }
        return new ParsedApiSpec("postman-collection", info.getString("name"), null,
                acc.build());
    }

    private void walk(JSONArray items, Map<String, String> variables,
                     MaterialEndpointAccumulator acc) {
        for (Object raw : items) {
            if (!(raw instanceof JSONObject item)) {
                continue;
            }
            JSONArray children = item.getJSONArray("item");
            if (children != null && !children.isEmpty()) {
                walk(children, variables, acc);
                continue;
            }
            JSONObject request = item.getJSONObject("request");
            if (request == null) {
                continue;
            }
            String method = request.getString("method");
            if (method == null || method.isBlank()) {
                method = "GET";
            }
            String rawUrl = urlText(request.get("url"), variables);
            if (rawUrl == null || rawUrl.isBlank()) {
                continue;
            }
            rawUrl = normalizeVariables(rawUrl);
            String key = acc.touch(rules, method.trim().toUpperCase(Locale.ROOT),
                    MaterialParsingSupport.pathOf(rawUrl));
            acc.setTitle(key, item.getString("name"));
            MaterialParsingSupport.addQueryPairs(acc, key,
                    MaterialParsingSupport.queryOf(rawUrl));
            Object headers = request.get("header");
            if (headers instanceof JSONArray headerArray) {
                String contentType = null;
                for (Object rawH : headerArray) {
                    if (!(rawH instanceof JSONObject h) || Boolean.TRUE.equals(h.get("disabled"))) {
                        continue;
                    }
                    String name = h.getString("key");
                    if (MaterialParsingSupport.isNoiseHeader(name)) {
                        continue;
                    }
                    if (name.toLowerCase(Locale.ROOT).equals("content-type")) {
                        contentType = h.getString("value");
                    } else {
                        acc.addParameter(key, new ApiParameter(name.trim(), "header", false,
                                "string", null, h.getString("value")));
                    }
                }
                acc.setContentType(key, contentType);
            }
            JSONObject body = request.getJSONObject("body");
            if (body != null && "raw".equals(body.getString("mode"))) {
                JSONObject options = body.getJSONObject("options");
                JSONObject rawOptions = options == null ? null : options.getJSONObject("raw");
                String language = rawOptions == null ? null : rawOptions.getString("language");
                if ("json".equalsIgnoreCase(language)) {
                    acc.setContentType(key, "application/json");
                }
            }
        }
    }

    private static Map<String, String> readVariables(JSONArray variableArray) {
        Map<String, String> out = new HashMap<>();
        if (variableArray == null) {
            return out;
        }
        for (Object raw : variableArray) {
            if (raw instanceof JSONObject v) {
                String key = v.getString("key");
                String value = v.getString("value");
                if (key != null && value != null && !value.isBlank()) {
                    out.put(key, value);
                }
            }
        }
        return out;
    }

    /** url field is either a plain string or a structured object; prefer raw. */
    private static String urlText(Object urlNode, Map<String, String> variables) {
        if (urlNode instanceof String s) {
            return resolve(s, variables);
        }
        if (urlNode instanceof JSONObject object) {
            String raw = object.getString("raw");
            if (raw != null && !raw.isBlank()) {
                return resolve(raw, variables);
            }
            JSONArray path = object.getJSONArray("path");
            if (path != null) {
                StringBuilder joined = new StringBuilder();
                for (Object segment : path) {
                    joined.append('/').append(segment == null ? "" : segment);
                }
                return joined.toString();
            }
        }
        return null;
    }

    private static String resolve(String text, Map<String, String> variables) {
        String out = text;
        for (Map.Entry<String, String> variable : variables.entrySet()) {
            out = out.replace("{{" + variable.getKey() + "}}", variable.getValue());
        }
        return out;
    }

    /** Remaining {{tokens}} and :name segments become {var} template positions. */
    private static String normalizeVariables(String url) {
        return url
                .replaceAll("\\{\\{[^}/]+\\}\\}(?=/|\\?|#|$)", "{var}")
                .replaceAll("(?<=/):[A-Za-z0-9_\\-]+(?=/|\\?|#|$)", "{var}");
    }
}
