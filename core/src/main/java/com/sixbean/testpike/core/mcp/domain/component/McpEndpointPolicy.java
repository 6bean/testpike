package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.executor.domain.component.ProdBlacklistGuard;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;


@Component
public class McpEndpointPolicy {

    
    private static final String[] METADATA_HOSTS = {"169.254.169.254", "fd00:ec2::254"};

    private final ProdBlacklistGuard prodBlacklistGuard;

    public McpEndpointPolicy(ProdBlacklistGuard prodBlacklistGuard) {
        this.prodBlacklistGuard = prodBlacklistGuard;
    }

    
    public String validate(String raw, String fieldLabel) {
        return validate(raw, fieldLabel, "MCP ");
    }

    
    public String validate(String raw, String fieldLabel, String sourcePrefix) {
        String value = raw == null ? "" : raw.trim();
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException e) {
            throw bad(sourcePrefix, fieldLabel, value,
                    "is not a valid URL; enter a full http or https address such as "
                            + "\"https://example.com/mcp\" and retry.");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || uri.getHost() == null || uri.getHost().isBlank()) {
            throw bad(sourcePrefix, fieldLabel, value,
                    "must be a full http or https URL including the host; enter the MCP server"
                            + " address in the MCP server dialog and retry.");
        }
        if (prodBlacklistGuard.matches(value)) {
            throw bad(sourcePrefix, fieldLabel, value,
                    "matches the production host blacklist; use the MCP server dialog to"
                            + " register a test environment address instead.");
        }
        String host = uri.getHost().toLowerCase();
        for (String metadata : METADATA_HOSTS) {
            if (host.equals(metadata)) {
                throw bad(sourcePrefix, fieldLabel, value,
                        "points at a cloud metadata endpoint (SSRF protection); use the MCP"
                                + " server dialog to register a normal test environment address.");
            }
        }
        return value;
    }

    private static ServiceException bad(String sourcePrefix, String fieldLabel, String value, String why) {
        return new ServiceException(sourcePrefix + fieldLabel + " \"" + value + "\" " + why
                + " To fix it, correct the value in the MCP server dialog and retry.",
                BizErrorCode.VALIDATION_ERROR);
    }
}
