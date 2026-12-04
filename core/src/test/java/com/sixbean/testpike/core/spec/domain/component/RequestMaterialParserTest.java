package com.sixbean.testpike.core.spec.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 fixtures for the request-material import family (BI batch, flow
 * evidence sources). Covers the three supported shapes — Chrome/Edge HAR
 * export, a raw curl command and a Postman v2.1 collection — plus format
 * detection and honest refusal on unknown payloads.
 * <p>Path folding (concrete numeric/uuid/template segments to the {var}
 * wildcard) is asserted through ContractMatchKeyRules so imported endpoints
 * land on the same match-key space as OpenAPI contract rows and the existing
 * bidirectional tagging joins keep working without a second normalizer.
 */
class RequestMaterialParserTest {

    private final ContractMatchKeyRules rules =
            new ContractMatchKeyRules(new ConfigCacheHolder());
    private final RequestMaterialParser parser = new RequestMaterialParser(
            new HarMaterialParser(rules),
            new CurlCommandParser(rules),
            new PostmanCollectionParser(rules));

    private ParsedApiSpec parse(String text) {
        return parser.parse(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void harEntriesFoldIntoDedupedTemplateEndpoints() {
        String har = """
                {
                  "log": {
                    "version": "1.2",
                    "entries": [
                      {"request": {
                         "method": "GET",
                         "url": "https://shop.demo.com/api/orders/10086?status=paid&trace=1",
                         "queryString": [{"name": "status", "value": "paid"},
                                         {"name": "trace", "value": "1"}],
                         "headers": [{"name": "Accept", "value": "application/json"},
                                     {"name": "User-Agent", "value": "Chrome"},
                                     {"name": ":method", "value": "GET"}]
                       },
                       "response": {"status": 200,
                                    "content": {"mimeType": "application/json"}}},
                      {"request": {
                         "method": "POST",
                         "url": "https://shop.demo.com/api/orders",
                         "queryString": [],
                         "headers": [{"name": "Content-Type", "value": "application/json"}],
                         "postData": {"mimeType": "application/json",
                                      "text": "{\\"item\\":\\"pen\\"}"}
                       },
                       "response": {"status": 201}},
                      {"request": {
                         "method": "GET",
                         "url": "https://shop.demo.com/api/orders/20260101?status=new",
                         "queryString": [{"name": "status", "value": "new"}],
                         "headers": []
                       },
                       "response": {"status": 200}}
                    ]
                  }
                }
                """;
        ParsedApiSpec spec = parse(har);
        assertEquals("har", spec.specFormat());
        assertEquals("shop.demo.com", spec.title());
        assertEquals(2, spec.endpoints().size(),
                "same method + folded path must collapse into one endpoint");

        ApiEndpoint list = spec.endpoints().get(0);
        ApiEndpoint create = spec.endpoints().get(1);
        assertEquals("GET /api/orders/{var}", list.endpointKey());
        assertEquals("POST /api/orders", create.endpointKey());
        assertEquals("application/json", create.requestContentType());
        assertTrue(list.parameters().stream().anyMatch(
                p -> p.name().equals("status") && p.location().equals("query")));
        assertTrue(list.parameters().stream().noneMatch(
                p -> p.name().equals("User-Agent") || p.name().equals(":method")),
                "noise and pseudo headers must not become parameters");
    }

    @Test
    void curlCommandParsesMethodHeadersAndQuery() {
        String curl = """
                curl -X PUT 'https://api.demo.com/v1/items/f4d9ba1e5c8a7f6b0e3d?mode=batch' \\
                  -H 'Authorization: Bearer t0k3n' \\
                  -H 'Content-Type: application/json' \\
                  --data-raw '{"qty":2}'
                """;
        ParsedApiSpec spec = parse(curl);
        assertEquals("curl", spec.specFormat());
        assertEquals("api.demo.com", spec.title());
        assertEquals(1, spec.endpoints().size());
        ApiEndpoint ep = spec.endpoints().get(0);
        assertEquals("PUT /v1/items/{var}", ep.endpointKey());
        assertEquals("application/json", ep.requestContentType());
        assertTrue(ep.parameters().stream().anyMatch(
                p -> p.name().equals("mode") && p.location().equals("query")));
        assertTrue(ep.parameters().stream().anyMatch(
                p -> p.name().equals("Authorization") && p.location().equals("header")));
    }

    @Test
    void curlWithoutExplicitMethodInfersPostOnDataGetOtherwise() {
        ParsedApiSpec getData = parse("curl https://api.demo.com/v1/status");
        assertEquals("GET /v1/status", getData.endpoints().get(0).endpointKey());
        ParsedApiSpec postData = parse(
                "curl https://api.demo.com/v1/report -d 'from=2026-11-01'");
        assertEquals("POST /v1/report", postData.endpoints().get(0).endpointKey());
    }

    @Test
    void postmanCollectionWalksFoldersAndResolvesVariables() {
        String collection = """
                {
                  "info": {
                    "name": "Demo Cart",
                    "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"
                  },
                  "variable": [{"key": "baseUrl", "value": "https://cart.demo.com"}],
                  "item": [
                    {"name": "Auth", "item": [
                      {"name": "login", "request": {
                         "method": "POST",
                         "header": [{"key": "Content-Type", "value": "application/json"}],
                         "body": {"mode": "raw", "raw": "{\\"user\\":\\"a\\"}",
                                  "options": {"raw": {"language": "json"}}},
                         "url": "{{baseUrl}}/auth/login"
                      }}
                    ]},
                    {"name": "get item", "request": {
                       "method": "GET",
                       "url": {
                         "raw": "{{baseUrl}}/items/:itemId?fields=all",
                         "host": ["cart.demo.com"],
                         "path": ["items", ":itemId"],
                         "query": [{"key": "fields", "value": "all"}]
                       }
                    }}
                  ]
                }
                """;
        ParsedApiSpec spec = parse(collection);
        assertEquals("postman-collection", spec.specFormat());
        assertEquals("Demo Cart", spec.title());
        assertEquals(2, spec.endpoints().size());
        // Rows come back sorted by endpointKey: GET ranks before POST.
        assertEquals("GET /items/{var}", spec.endpoints().get(0).endpointKey());
        assertEquals("POST /auth/login", spec.endpoints().get(1).endpointKey());
        assertEquals("application/json", spec.endpoints().get(1).requestContentType());
        assertTrue(spec.endpoints().get(0).parameters().stream().anyMatch(
                p -> p.name().equals("fields") && p.location().equals("query")));
    }

    @Test
    void unknownAndEmptyMaterialIsRefusedHonestly() {
        assertThrows(ServiceException.class, () -> parse("hello, this is not a capture"));
        assertThrows(ServiceException.class, () -> parse(""));
        assertThrows(ServiceException.class,
                () -> parse("{\"log\": {\"entries\": []}}"));
    }
}
