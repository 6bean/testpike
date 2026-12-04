package com.sixbean.testpike.admin.auth.infrastructure.remote.client;

import com.sixbean.testpike.admin.auth.api.dto.SsoUser;
import com.sixbean.testpike.admin.auth.app.component.MockUserCatalog;
import com.sixbean.testpike.common.exception.BizErrorCode;


import com.sixbean.testpike.common.exception.ServiceException;


public final class MockSsoClient implements SsoClient {

    private static final String CODE_PREFIX = "mock-";

    private final String frontendBase;
    private final MockUserCatalog catalog;

    public MockSsoClient(String frontendBase, MockUserCatalog catalog) {
        this.frontendBase = frontendBase;
        this.catalog = catalog;
    }

    @Override
    public String authorizeUrl(String redirectUri) {
        String target = (redirectUri == null || redirectUri.isBlank()) ? frontendBase : redirectUri;
        return target + (target.contains("?") ? "&" : "?") + "code=" + CODE_PREFIX
                + catalog.all().get(0).username();
    }

    @Override
    public SsoUser loginByCode(String code) {
        if (code == null || !code.startsWith(CODE_PREFIX)) {
            // Refusal guidance: name the received value, show the expected shape and the real entry to retry
            String received = (code == null) ? "null" : code;
            throw new ServiceException("The login authorization code is invalid (received: " + received
                    + "; codes must start with mock-, e.g. mock-admin). Please return to the login page and sign in again to start a new authorization",
                    BizErrorCode.UNAUTHORIZED);
        }
        String username = code.substring(CODE_PREFIX.length());
        SsoUser user = catalog.findByUsername(username);
        if (user == null) {
            throw new ServiceException("Login user \"" + username + "\" does not exist or is disabled. "
                    + "Please check the account on the Users page under System Administration, or switch to a valid account and sign in again",
                    BizErrorCode.UNAUTHORIZED);
        }
        return user;
    }

    @Override
    public void logout(String token) {
    }
}
