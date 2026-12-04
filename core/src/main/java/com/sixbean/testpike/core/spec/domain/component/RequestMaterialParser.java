package com.sixbean.testpike.core.spec.domain.component;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Request-material import facade (HAR / curl / Postman v2.1).
 * <p>Format is detected from the payload itself so one upload door accepts all
 * three capture sources; parsing, path folding and endpoint deduplication stay
 * on the shared single sources ({@link ContractMatchKeyRules} match keys,
 * {@link OpenApiSpecParser#structureHash}), which keeps imported material rows
 * inside the same inventory/tagging join space as OpenAPI contract rows.
 */
@Component
public class RequestMaterialParser {

    public static final String FORMAT_HAR = "har";
    public static final String FORMAT_CURL = "curl";
    public static final String FORMAT_POSTMAN = "postman-collection";

    private final HarMaterialParser harMaterialParser;
    private final CurlCommandParser curlCommandParser;
    private final PostmanCollectionParser postmanCollectionParser;

    public RequestMaterialParser(HarMaterialParser harMaterialParser,
                                 CurlCommandParser curlCommandParser,
                                 PostmanCollectionParser postmanCollectionParser) {
        this.harMaterialParser = harMaterialParser;
        this.curlCommandParser = curlCommandParser;
        this.postmanCollectionParser = postmanCollectionParser;
    }

    public ParsedApiSpec parse(byte[] content) {
        if (content == null || content.length == 0) {
            throw MaterialParsingSupport.refuse(
                    "The imported material is empty; upload a non-empty file.");
        }
        String text = new String(content, StandardCharsets.UTF_8).trim();
        if (text.toLowerCase(java.util.Locale.ROOT).startsWith("curl")) {
            return curlCommandParser.parse(text);
        }
        if (text.startsWith("{")) {
            Object tree;
            try {
                tree = JSON.parse(text);
            } catch (RuntimeException e) {
                throw MaterialParsingSupport.refuse(
                        "The JSON material could not be parsed.");
            }
            if (tree instanceof JSONObject root) {
                if (root.containsKey("log") || root.containsKey("entries")) {
                    return harMaterialParser.parse(text);
                }
                if (root.containsKey("info") && root.containsKey("item")) {
                    return postmanCollectionParser.parse(text);
                }
            }
        }
        throw MaterialParsingSupport.refuse(
                "Unrecognized request material format.");
    }
}
