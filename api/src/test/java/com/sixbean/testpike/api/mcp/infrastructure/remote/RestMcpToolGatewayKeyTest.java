package com.sixbean.testpike.api.mcp.infrastructure.remote;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Refusals raised by the MCP tool gateway carry the stable message key plus the
 * positional values the locale sentence interpolates, so the UI can render the
 * sentence in the user's language while the Chinese text stays the fallback.
 *
 * <p>Every case below is decided from the call arguments alone, ahead of the
 * first core hop, so the gateway is built against an unreachable base URL on
 * purpose: a future edit that moves a shape check behind a hop fails here.
 */
class RestMcpToolGatewayKeyTest {

    private static final McpCaller CALLER = McpCaller.unrestricted(4242L);

    private final RestMcpToolGateway gateway = new RestMcpToolGateway("http://127.0.0.1:9");

    private ServiceException refuse(String tool, Map<String, Object> arguments) {
        return assertThrows(ServiceException.class, () -> gateway.invoke(tool, arguments, CALLER));
    }

    @Test
    void unknownToolCarriesKeyAndName() {
        ServiceException error = refuse("no_such_tool", Map.of());

        assertEquals("mcp.gateway.tool.unknown", error.getMessageKey());
        assertArrayEquals(new Object[] {"no_such_tool"}, error.getParams());
    }

    @Test
    void missingProjectIdNamesTheParameter() {
        ServiceException error = refuse("get_cases", Map.of());

        assertEquals("mcp.gateway.arg.required", error.getMessageKey());
        assertArrayEquals(new Object[] {"project_id"}, error.getParams());
    }

    @Test
    void suiteFilterRefusalCarriesKey() {
        ServiceException error = refuse("get_cases", Map.of("project_id", 7, "suite_id", 11));

        assertEquals("mcp.gateway.case.suite_filter_unsupported", error.getMessageKey());
    }

    @Test
    void missingSelectionCarriesKey() {
        ServiceException error = refuse("exec.run", Map.of("project_id", 7));

        assertEquals("mcp.gateway.selection.absent", error.getMessageKey());
    }

    @Test
    void ambiguousSelectionCarriesKey() {
        ServiceException error = refuse("exec.run", Map.of(
                "project_id", 7,
                "selection", Map.of("suite_id", 11, "case_ids", List.of(3))));

        assertEquals("mcp.gateway.selection.ambiguous", error.getMessageKey());
    }

    @Test
    void emptyCaseListCarriesKey() {
        ServiceException error = refuse("exec.run", Map.of(
                "project_id", 7,
                "selection", Map.of("case_ids", List.of())));

        assertEquals("mcp.gateway.selection.cases_empty", error.getMessageKey());
    }

    @Test
    void nonArrayCaseListCarriesNameAndOutcome() {
        ServiceException error = refuse("exec.run", Map.of(
                "project_id", 7,
                "selection", Map.of("case_ids", "abc")));

        assertEquals("mcp.gateway.selection.not_array", error.getMessageKey());
        assertArrayEquals(new Object[] {"case_ids", "未提交执行"}, error.getParams());
    }

    @Test
    void nonNumericCaseIdCarriesNameAndOutcome() {
        ServiceException error = refuse("exec.run", Map.of(
                "project_id", 7,
                "selection", Map.of("case_ids", List.of("abc"))));

        assertEquals("mcp.gateway.selection.not_numeric", error.getMessageKey());
        assertArrayEquals(new Object[] {"case_ids", "未提交执行"}, error.getParams());
    }

    @Test
    void emptyRequirementListCarriesKey() {
        ServiceException error = refuse("gen.cases_from_requirement", Map.of("project_id", 7));

        assertEquals("mcp.gateway.gen.requirements_empty", error.getMessageKey());
    }
}
