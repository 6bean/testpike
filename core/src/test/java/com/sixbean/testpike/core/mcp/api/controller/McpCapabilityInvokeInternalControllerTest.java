package com.sixbean.testpike.core.mcp.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityInvokeInput;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityInvokeView;
import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeResolution;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the single internal invoke door the agent channel posts to.
 *
 * <p>Covered: the route is really mapped as a POST next to the registry path; an unknown key is
 * answered rather than left empty; a data-changing capability is answered with its tool route and
 * runs nothing; an absent body neither fails the call nor widens it.
 */
@SpringBootTest(classes = CoreApplication.class)
class McpCapabilityInvokeInternalControllerTest {

    private static final String INVOKE_PATTERN = "/internal/mcp-capabilities/{capabilityKey}/invoke";

    @Autowired
    private McpCapabilityInvokeInternalController door;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private Set<String> mappedPostPaths() {
        return handlerMapping.getHandlerMethods().keySet().stream()
                .filter(info -> info.getMethodsCondition().getMethods().contains(RequestMethod.POST))
                .flatMap(info -> info.getPatternValues().stream())
                .collect(Collectors.toSet());
    }

    @Test
    void theInvokeRouteIsMappedForPost() {
        Set<String> paths = mappedPostPaths();
        assertTrue(paths.contains(INVOKE_PATTERN),
                "the invoke route must be mapped, found: " + paths.stream()
                        .filter(path -> path.contains("mcp-capabilities")).sorted().toList());
    }

    @Test
    void anUnknownKeyIsAnsweredWithTheDiscoveryPointer() {
        Response<McpCapabilityInvokeView> answer = door.invoke("no_such.capability",
                new McpCapabilityInvokeInput(Map.of(), List.of("mcp.*"), null, 7L, 11L));

        McpCapabilityInvokeView view = answer.getData();
        assertNotNull(view);
        assertEquals(McpCapabilityInvokeResolution.ACTION_REFUSE, view.action());
        assertTrue(view.message().contains("no_such.capability"));
        assertTrue(view.message().contains("search_capabilities"));
    }

    @Test
    void aDataChangingCapabilityIsAnsweredWithItsToolRouteAndRunsNothing() {
        Response<McpCapabilityInvokeView> answer = door.invoke("create_case",
                new McpCapabilityInvokeInput(Map.of(), List.of("mcp.*"), null, 7L, 11L));

        McpCapabilityInvokeView view = answer.getData();
        assertNotNull(view);
        assertEquals(McpCapabilityInvokeResolution.ACTION_TOOL_NAME, view.action());
        assertTrue(view.writeFlag());
        assertTrue(view.message().contains("create_case"));
        assertEquals(null, view.readResult(), "no read may run for a data-changing capability");
    }

    @Test
    void anAbsentBodyIsRefusedRatherThanWideningTheCall() {
        Response<McpCapabilityInvokeView> answer = door.invoke("doc.get", null);

        McpCapabilityInvokeView view = answer.getData();
        assertNotNull(view);
        assertEquals(McpCapabilityInvokeResolution.ACTION_REFUSE, view.action(),
                "a call with no scopes may address nothing");
        assertTrue(view.message().contains("doc.get"));
    }
}
