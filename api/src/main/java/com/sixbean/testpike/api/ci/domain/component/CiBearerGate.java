package com.sixbean.testpike.api.ci.domain.component;

import com.sixbean.testpike.api.mcp.domain.component.McpAuthResult;
import com.sixbean.testpike.api.mcp.domain.component.McpBearerAuthenticator;
import com.sixbean.testpike.api.mcp.domain.component.McpPrincipal;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;


@Component
public class CiBearerGate {

 
    static final String CI_SCOPE = "ci";

    private final McpBearerAuthenticator authenticator;

    public CiBearerGate(McpBearerAuthenticator authenticator) {
        this.authenticator = authenticator;
    }

    
    public McpPrincipal requireCiPrincipal(String authorizationHeader) {
        McpAuthResult result = authenticator.authenticate(authorizationHeader);
        if (!result.authenticated()) {
            throw new ServiceException(result.message(), BizErrorCode.UNAUTHORIZED);
        }
        McpPrincipal principal = result.principal();
        if (principal == null || principal.scopes().stream().noneMatch(CI_SCOPE::equals)) {
            throw new ServiceException("This API Token has no ci scope: open the API Token page in "
                    + "the testPike console, check the CI trigger (ci) scope when creating or editing the token, then retry",
                    BizErrorCode.FORBIDDEN);
        }
        return principal;
    }
}
