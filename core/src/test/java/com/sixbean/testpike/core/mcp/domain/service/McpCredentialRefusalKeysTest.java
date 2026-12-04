package com.sixbean.testpike.core.mcp.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.config.domain.component.ConfigCipher;
import com.sixbean.testpike.core.mcp.api.dto.McpServerInfo;
import com.sixbean.testpike.core.mcp.domain.component.McpEndpointPolicy;
import com.sixbean.testpike.core.mcp.domain.component.McpHandshakeClient;
import com.sixbean.testpike.core.mcp.domain.service.impl.McpConnectivityServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A stored MCP credential that no longer decrypts must refuse the connection
 * test with the stable message key plus the server id, so the reader is told
 * which server row to re-enter the credential for.
 */
class McpCredentialRefusalKeysTest {

    private final NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);
    private final com.sixbean.testpike.core.mcp.domain.service.McpServerService serverService =
            mock(com.sixbean.testpike.core.mcp.domain.service.McpServerService.class);
    private final McpServerInfo server = mock(McpServerInfo.class);
    private final McpEndpointPolicy policy = mock(McpEndpointPolicy.class);
    private final ConfigCipher cipher = mock(ConfigCipher.class);
    private final McpConnectivityServiceImpl service = new McpConnectivityServiceImpl(
            named,
            serverService,
            mock(McpHandshakeClient.class),
            policy,
            cipher,
            mock(AuditLogService.class));

    @Test
    void undecryptableCredentialCarriesStableKeyAndServerId() {
        long serverId = 77L;
        when(serverService.get(serverId)).thenReturn(server);
        when(server.endpoint()).thenReturn("http://mcp.example.com");
        when(policy.validate(anyString(), anyString())).thenReturn("http://mcp.example.com");
        when(named.queryForObject(anyString(), any(org.springframework.jdbc.core.namedparam.SqlParameterSource.class),
                org.mockito.ArgumentMatchers.eq(String.class))).thenReturn("sealed-value");
        ServiceException cipherFailure = new ServiceException("cipher rejected", BizErrorCode.INTERNAL_ERROR);
        when(cipher.decrypt("sealed-value")).thenThrow(cipherFailure);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.test(1L, serverId));

        assertEquals("mcp.connectivity.credential_decrypt_failed", refusal.getMessageKey());
        assertArrayEquals(new Object[]{serverId}, refusal.getParams());
    }
}
