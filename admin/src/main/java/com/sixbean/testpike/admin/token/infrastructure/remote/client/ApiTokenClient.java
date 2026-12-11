package com.sixbean.testpike.admin.token.infrastructure.remote.client;

import com.sixbean.testpike.admin.token.api.dto.ApiTokenCreateRequest;
import com.sixbean.testpike.admin.token.api.dto.ApiTokenCreatedView;
import com.sixbean.testpike.admin.token.api.dto.McpToolCatalogItem;
import com.sixbean.testpike.admin.token.api.dto.ApiTokenUpdateRequest;
import com.sixbean.testpike.admin.token.api.dto.ApiTokenUsageView;
import com.sixbean.testpike.admin.token.api.dto.ApiTokenView;

import java.util.List;


public interface ApiTokenClient {

    List<ApiTokenView> listByUser(long userId);

    ApiTokenCreatedView create(long userId, ApiTokenCreateRequest request);

    /** Detail read for the drawer (owner ∪ admin decided once in core). */
    ApiTokenView detail(long id, long operatorId);

    /** Second edit of the display face; the secret is untouched (rotate is a separate verb). */
    ApiTokenView update(long id, long operatorId, ApiTokenUpdateRequest request);

    /** Fresh one-time plaintext for the same token identity; the old secret dies at once. */
    ApiTokenCreatedView rotate(long id, long operatorId);

    void revoke(long id, long operatorId);

    /** GA3 usage roll-up (core /internal/mcp-tokens/{id}/usage; owner ∪ admin read-through decided once in core). */
    ApiTokenUsageView usage(long tokenId, long operatorId);

    /** Registered MCP tool names the token form offers as allowlist options (core registry, one list). */
    List<McpToolCatalogItem> mcpToolCatalog(long operatorId);
}
