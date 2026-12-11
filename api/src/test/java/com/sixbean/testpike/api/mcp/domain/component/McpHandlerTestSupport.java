package com.sixbean.testpike.api.mcp.domain.component;

import com.sixbean.testpike.api.mcp.infrastructure.remote.McpCaller;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpPassThroughRemoteTool;
import com.sixbean.testpike.api.mcp.infrastructure.remote.McpToolGateway;
import com.sixbean.testpike.api.mcp.infrastructure.remote.RestCoreConfigClient;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Wiring shared by every external-face test: the Redis template behind the idempotency guard, the
 * config client stub and the recording tool gateway are the same objects on each face, so they are
 * built here once instead of being copied into each test class.
 */
final class McpHandlerTestSupport {

    private McpHandlerTestSupport() {
    }

    static StringRedisTemplate newRedis() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory("localhost", 6379);
        factory.afterPropertiesSet();
        StringRedisTemplate template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
        return template;
    }

    /** Config client whose refresh windows never expire inside a test run. */
    static RestCoreConfigClient stubConfigClient() {
        RestCoreConfigClient client = mock(RestCoreConfigClient.class);
        when(client.secondsSupplier(anyString(), anyLong())).thenReturn(() -> 300L);
        return client;
    }

    /**
     * Tool gateway test double: records every reach and answers with a canned payload. A face test
     * that does not exercise a channel leaves its counter at zero, which is exactly what the
     * contracts assert, so one double serves every face.
     */
    static final class FaceGateway implements McpToolGateway {

        List<McpPassThroughRemoteTool> passThroughTools = List.of();
        String passThroughResponse = "{}";
        int passThroughCalls;
        String lastEndpointKey;
        Map<String, Object> lastArguments;
        long lastUserId;
        RuntimeException failure;

        String toolResponse = "{}";
        int toolCalls;
        String lastTool;

        /** Names this double does not route (mirrors the real route-table membership answer). */
        List<String> unrouted = List.of();

        @Override
        public boolean routes(String toolName) {
            return !unrouted.contains(toolName);
        }

        String tokenUsageResponse = "{}";
        int tokenUsageCalls;
        long lastTokenUsageId;
        long lastTokenUsageOperator;

        @Override
        public String tokenUsage(long tokenId, long operatorUserId) {
            tokenUsageCalls++;
            lastTokenUsageId = tokenId;
            lastTokenUsageOperator = operatorUserId;
            return failOr(tokenUsageResponse);
        }

        @Override
        public List<McpPassThroughRemoteTool> listPassThroughTools() {
            return passThroughTools;
        }

        @Override
        public String invokePassThrough(String endpointKey, Map<String, Object> arguments,
                                        long operatorUserId) {
            passThroughCalls++;
            lastEndpointKey = endpointKey;
            lastArguments = arguments;
            lastUserId = operatorUserId;
            return failOr(passThroughResponse);
        }

        @Override
        public String invoke(String toolName, Map<String, Object> arguments, McpCaller caller) {
            toolCalls++;
            lastTool = toolName;
            lastArguments = arguments;
            return failOr(toolResponse);
        }

        private String failOr(String answer) {
            if (failure != null) {
                throw failure;
            }
            return answer;
        }
    }
}
