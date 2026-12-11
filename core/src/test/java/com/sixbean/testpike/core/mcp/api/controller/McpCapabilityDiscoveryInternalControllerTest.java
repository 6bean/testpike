package com.sixbean.testpike.core.mcp.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityDetailView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityPageView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityView;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the discovery door the agent channel calls: the three routes are really
 * mapped, the scope set narrows every answer, and an unknown key refuses with a stable
 * message key instead of answering with an empty body.
 *
 * <p>Expectations derive from the rows the registry holds rather than fixed counts, so the
 * seed may grow while a dropped route, a filter that ignores its input or a scope leak
 * still turns this contract red.
 */
@SpringBootTest(classes = CoreApplication.class)
class McpCapabilityDiscoveryInternalControllerTest {

    private static final int PAGE_SIZE = 5;

    @Autowired
    private McpCapabilityDiscoveryInternalController door;

    @Autowired
    private McpCapabilityService service;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private List<String> allScopes() {
        return service.listActive().stream().map(McpCapabilityView::scope).distinct().toList();
    }

    private Set<String> mappedKeys() {
        return handlerMapping.getHandlerMethods().keySet().stream()
                .filter(info -> info.getMethodsCondition().getMethods().contains(RequestMethod.GET))
                .flatMap(info -> info.getPatternValues().stream())
                .collect(Collectors.toSet());
    }

    @Test
    void threeDiscoveryRoutesAreMappedForGet() {
        Set<String> paths = mappedKeys();
        assertTrue(paths.contains("/internal/mcp-capabilities"),
                "the page route must be mapped, found: " + paths.stream()
                        .filter(path -> path.contains("mcp-capabilities")).sorted().toList());
        assertTrue(paths.contains("/internal/mcp-capabilities/search"),
                "the search route must be mapped before the key route takes the segment");
        assertTrue(paths.contains("/internal/mcp-capabilities/{capabilityKey}"),
                "the describe route must be mapped");
    }

    @Test
    void pageNarrowsExactlyLikeTheRegistry() {
        String domain = service.listActive().stream().map(McpCapabilityView::rbacDomain)
                .filter(value -> value != null && !value.isBlank()).findFirst().orElseThrow();

        McpCapabilityPageView direct = service.pageActive(domain, null, 1, PAGE_SIZE, allScopes());
        McpCapabilityPageView throughDoor = door.page(domain, null, 1, PAGE_SIZE, allScopes()).getData();

        assertNotNull(throughDoor, "the door must answer with a page body");
        assertEquals(direct.total(), throughDoor.total(), "the door must pass the filters through unchanged");
        assertEquals(direct.list().stream().map(McpCapabilityView::capabilityKey).toList(),
                throughDoor.list().stream().map(McpCapabilityView::capabilityKey).toList(),
                "the door must return the same rows in the same registry order");
        assertTrue(throughDoor.list().stream().allMatch(row -> domain.equals(row.rbacDomain())),
                "a domain filter must not leak rows of another domain through the door");
        assertTrue(throughDoor.list().size() <= PAGE_SIZE, "a page must never exceed the page size");
    }

    @Test
    void scopeSetDecidesWhatTheDoorAnswers() {
        List<McpCapabilityView> full = service.listActive();
        String scope = full.get(0).scope();

        McpCapabilityPageView granted = door.page(null, null, 1, PAGE_SIZE, List.of(scope)).getData();
        assertNotNull(granted);
        long inScope = full.stream().filter(row -> scope.equals(row.scope())).count();
        assertEquals(inScope, granted.total(), "one granted scope must answer exactly its rows");
        assertTrue(granted.list().stream().allMatch(row -> scope.equals(row.scope())),
                "a token granted one scope must not read another scope through the door");

        assertEquals(0, door.page(null, null, 1, PAGE_SIZE, List.of()).getData().total(),
                "a token without scopes addresses nothing");
        assertEquals(0, door.search(null, List.of()).getData().size(),
                "search must honour the same scope intersection");
    }

    @Test
    void searchFindsRegisteredKeysAndStaysWithinTheRegistry() {
        List<McpCapabilityView> full = service.listActive();
        McpCapabilityView sample = full.get(0);
        String keyword = sample.capabilityKey().substring(0, Math.min(6, sample.capabilityKey().length()));

        List<McpCapabilityView> hits = door.search(keyword, allScopes()).getData();
        assertNotNull(hits);
        assertTrue(hits.stream().anyMatch(row -> row.capabilityKey().equals(sample.capabilityKey())),
                "searching a registered key must find it through the door");
        Set<String> known = full.stream().map(McpCapabilityView::capabilityKey).collect(Collectors.toSet());
        assertTrue(hits.stream().allMatch(row -> known.contains(row.capabilityKey())),
                "search must never answer a key the registry does not hold");
    }

    @Test
    void describeCarriesThePageAnchorAndRefusesUnknownKeys() {
        McpCapabilityView sample = service.listActive().stream()
                .sorted(Comparator.comparing(McpCapabilityView::sortNo))
                .findFirst().orElseThrow();

        Response<McpCapabilityDetailView> answer = door.describe(sample.capabilityKey(), allScopes());
        McpCapabilityDetailView detail = answer.getData();
        assertNotNull(detail, "a registered key must be described");
        assertEquals(sample.capabilityKey(), detail.capabilityKey());
        assertFalse(detail.titleEn().isBlank(), "the description carries both titles for the caller's language");
        assertEquals(sample.pageAnchor(), detail.pageAnchor(),
                "the description must carry the page anchor the registry row holds");

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> door.describe("no_such_capability", allScopes()));
        assertEquals("mcp.capability.unknown", refusal.getMessageKey(),
                "an unknown key must refuse with a stable message key, not an empty answer");
        ServiceException withoutScope = assertThrows(ServiceException.class,
                () -> door.describe(sample.capabilityKey(), List.of()));
        assertEquals("mcp.capability.unknown", withoutScope.getMessageKey(),
                "an empty scope set must not describe anything either");
    }
}
