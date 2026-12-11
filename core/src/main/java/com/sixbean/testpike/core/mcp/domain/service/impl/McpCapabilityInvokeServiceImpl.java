package com.sixbean.testpike.core.mcp.domain.service.impl;

import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessReadRequest;
import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessReadResult;
import com.sixbean.testpike.core.apiaccess.domain.service.ApiAccessService;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityInvokeView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityResolveView;
import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeResolution;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityInvokeService;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityService;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * Key-addressed invoke door.
 *
 * <p>The registry face answers which channel a key takes; this door only acts on that answer.
 * A read capability is handed to the endpoint pass-through channel, which already owns the
 * policy, scope guard, budget and request shaping for reads — so a read performed here behaves
 * exactly like one performed through any other entry, and the route comes from the registry row
 * rather than from a route composed at this layer.
 *
 * <p>A capability that changes data is not executed here. The answer repeats the tool route that
 * carries its idempotency and confirmation obligations, so the write keeps travelling through the
 * one door that can settle it, and no second write path is created.
 */
@Service
public class McpCapabilityInvokeServiceImpl implements McpCapabilityInvokeService {

    private final McpCapabilityService capabilityService;
    private final ApiAccessService apiAccessService;

    public McpCapabilityInvokeServiceImpl(McpCapabilityService capabilityService,
                                          ApiAccessService apiAccessService) {
        this.capabilityService = capabilityService;
        this.apiAccessService = apiAccessService;
    }

    @Override
    public McpCapabilityInvokeView invoke(String capabilityKey, Map<String, Object> arguments,
                                          Collection<String> grantedScopes, Long callerProjectId,
                                          Long operatorId, Long taskId) {
        Optional<McpCapabilityResolveView> resolved =
                capabilityService.resolve(capabilityKey, grantedScopes, callerProjectId);
        if (resolved.isEmpty()) {
            // Every call gets an answer: an unknown key is a refusal that names the key and the
            // discovery entry, never an empty result the caller has to interpret.
            McpCapabilityResolveView unknown = McpCapabilityInvokeResolution.unknown(capabilityKey);
            return new McpCapabilityInvokeView(unknown.capabilityKey(),
                    McpCapabilityInvokeResolution.ACTION_REFUSE, unknown.message(), false, null, null);
        }
        McpCapabilityResolveView verdict = resolved.get();
        if (!McpCapabilityInvokeResolution.ACTION_READ.equals(verdict.action())) {
            return new McpCapabilityInvokeView(verdict.capabilityKey(), verdict.action(),
                    verdict.message(), verdict.writeFlag(), null, null);
        }
        if (verdict.endpointKey() == null || verdict.endpointKey().isBlank()) {
            return new McpCapabilityInvokeView(verdict.capabilityKey(),
                    McpCapabilityInvokeResolution.ACTION_REFUSE,
                    "Capability '" + verdict.capabilityKey() + "' has no endpoint bound on its tool row,"
                            + " so it cannot run as a read; ask an administrator to bind a route for it.",
                    false, null, null);
        }
        Map<String, Object> declared = arguments == null ? Map.of() : arguments;
        ApiAccessReadResult result = apiAccessService.read(operatorId, taskId,
                new ApiAccessReadRequest(verdict.endpointKey(), declared));
        return new McpCapabilityInvokeView(verdict.capabilityKey(),
                McpCapabilityInvokeResolution.ACTION_READ, "", false, verdict.endpointKey(), result);
    }
}
