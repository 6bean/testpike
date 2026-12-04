package com.sixbean.testpike.admin.auth.app.component;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class JwtAuthFilterStorageFileWhitelistTest {

    private JwtAuthFilter filter() {
        return new JwtAuthFilter(null, null, null, null);
    }

    @Test
    void presignedDownloadAndDirectUploadPathsPass() {
        MockHttpServletRequest get = new MockHttpServletRequest("GET",
                "/storage/files/2/script/202609/ab12-a.txt");
        MockHttpServletRequest put = new MockHttpServletRequest("PUT",
                "/storage/files/5/artifact/202609/0011-b.zip");
        assertTrue(filter().shouldNotFilter(get), "signed download URL has no JWT consumer and must pass");
        assertTrue(filter().shouldNotFilter(put), "signed direct-upload PUT must pass");
    }

    @Test
    void otherStoragePathsStillRequireJwt() {
        assertFalse(filter().shouldNotFilter(new MockHttpServletRequest("GET", "/storage/config")),
                "config endpoint is outside the pass-through scope");
        assertFalse(filter().shouldNotFilter(new MockHttpServletRequest("GET", "/storage/filesX")),
                "prefix match requires the slash; /storage/filesX must not pass");
        assertFalse(filter().shouldNotFilter(new MockHttpServletRequest("GET", "/api/v1/users")));
    }
}
