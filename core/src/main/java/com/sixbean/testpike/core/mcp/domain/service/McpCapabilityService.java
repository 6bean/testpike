package com.sixbean.testpike.core.mcp.domain.service;

import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityDetailView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityPageView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityResolveView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityView;
import com.sixbean.testpike.core.mcp.api.dto.McpToolRuntimeDefinitionView;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Read face of the capability registry: what the agent channel may address today. */
public interface McpCapabilityService {

    /** Active capabilities in registry order (sort number, then key). */
    List<McpCapabilityView> listActive();

    /** One capability by its stable key, empty when unknown. */
    Optional<McpCapabilityView> findByKey(String capabilityKey);

    /**
     * Discovery entry: one page of active capabilities, narrowed by domain, keyword
     * and the token scope set. A null or empty scope set addresses nothing.
     */
    McpCapabilityPageView pageActive(String domain, String keyword, int page, int pageSize,
                                     Collection<String> grantedScopes);

    /** Discovery entry: active capabilities whose key, titles or path match the keyword. */
    List<McpCapabilityView> search(String keyword, Collection<String> grantedScopes);

    /** Discovery entry: request shape, write flag, scope and page anchor of one capability. */
    Optional<McpCapabilityDetailView> describe(String capabilityKey, Collection<String> grantedScopes);

    /**
     * Key-addressed invoke entry: may this token address the capability at all, and through which
     * channel. Empty when no registry row carries the key; a refusal is a value, not an exception,
     * so the caller always receives text it can act on.
     */
    Optional<McpCapabilityResolveView> resolve(String capabilityKey, Collection<String> grantedScopes,
                                               Long callerProjectId);

    /**
     * Runtime definitions of every exposed capability, in registry order — the exact set the
     * external MCP face advertises to agents. Description, request schema and the write class come
     * from the bound tool row, so the wire text has one editable home.
     */
    List<McpToolRuntimeDefinitionView> listRuntimeDefinitions();
}
