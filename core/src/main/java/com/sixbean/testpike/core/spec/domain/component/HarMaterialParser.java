package com.sixbean.testpike.core.spec.domain.component;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * Chrome/Edge HAR export to draft endpoints.
 * <p>Each logged entry folds onto the shared match-key space (ids collapse to
 * the {var} wildcard), repeated calls of one endpoint merge their query and
 * header parameters, and browser noise headers never pollute the draft. The
 * spec title carries the capture host so the inventory row reads as
 * "har-sourced material" exactly like the mock provenance badges do.
 */
@Component
public class HarMaterialParser {

    private final ContractMatchKeyRules rules;

    public HarMaterialParser(ContractMatchKeyRules rules) {
        this.rules = rules;
    }

    public ParsedApiSpec parse(String content) {
        JSONObject root = MaterialParsingSupport.readJson(content, "HAR with log.entries");
        JSONObject log = root.getJSONObject("log");
        if (log == null) {
            log = root;
        }
        JSONArray entries = log.getJSONArray("entries");
        if (entries == null || entries.isEmpty()) {
            throw MaterialParsingSupport.refuse(
                    "The HAR file carries no request entries to import.");
        }
        MaterialEndpointAccumulator acc = new MaterialEndpointAccumulator();
        String host = null;
        for (Object raw : entries) {
            JSONObject entry = raw instanceof JSONObject e ? e : null;
            JSONObject request = entry == null ? null : entry.getJSONObject("request");
            if (request == null) {
                continue;
            }
            String method = request.getString("method");
            String url = request.getString("url");
            if (method == null || method.isBlank() || url == null || url.isBlank()) {
                continue;
            }
            method = method.trim().toUpperCase(Locale.ROOT);
            if (host == null) {
                host = MaterialParsingSupport.hostOf(url);
            }
            String key = acc.touch(rules, method, MaterialParsingSupport.pathOf(url));
            JSONArray query = request.getJSONArray("queryString");
            if (query == null) {
                MaterialParsingSupport.addQueryPairs(acc, key,
                        MaterialParsingSupport.queryOf(url));
            } else {
                for (Object rawQ : query) {
                    if (rawQ instanceof JSONObject q) {
                        String name = q.getString("name");
                        if (name != null && !name.isBlank()) {
                            acc.addParameter(key, new ApiParameter(name.trim(), "query",
                                    false, "string", null, q.getString("value")));
                        }
                    }
                }
            }
            for (Object rawH : orEmpty(request.getJSONArray("headers"))) {
                if (rawH instanceof JSONObject h) {
                    String name = h.getString("name");
                    String value = h.getString("value");
                    if (name == null || MaterialParsingSupport.isNoiseHeader(name)) {
                        continue;
                    }
                    if (name.toLowerCase(Locale.ROOT).equals("content-type")) {
                        acc.setContentType(key, value);
                    } else {
                        acc.addParameter(key, new ApiParameter(name.trim(), "header",
                                false, "string", null, value));
                    }
                }
            }
            JSONObject postData = request.getJSONObject("postData");
            if (postData != null && postData.getString("mimeType") != null) {
                acc.setContentType(key, postData.getString("mimeType"));
            }
            acc.setTitle(key, method + " " + MaterialParsingSupport.pathOf(url));
        }
        List<ApiEndpoint> endpoints = acc.build();
        if (endpoints.isEmpty()) {
            throw MaterialParsingSupport.refuse(
                    "The HAR entries contain no usable method/url pairs.");
        }
        return new ParsedApiSpec("har", host, null, endpoints);
    }

    private static JSONArray orEmpty(JSONArray array) {
        return array == null ? new JSONArray() : array;
    }
}
