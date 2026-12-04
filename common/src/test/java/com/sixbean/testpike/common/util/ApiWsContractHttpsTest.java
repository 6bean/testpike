package com.sixbean.testpike.common.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Locks the four-value transport vocabulary and the family helpers (11-28 https rule). */
class ApiWsContractHttpsTest {

    @Test
    void normalizeAcceptsFourTransports() {
        assertEquals("http", ApiWsContract.normalize(null));
        assertEquals("https", ApiWsContract.normalize("HTTPS"));
        assertEquals("ws", ApiWsContract.normalize(" ws "));
        assertEquals("wss", ApiWsContract.normalize("wss"));
        assertNull(ApiWsContract.normalize("ftp"));
    }

    @Test
    void familyHelpersCoverTlsVariants() {
        assertTrue(ApiWsContract.isHttp("http"));
        assertTrue(ApiWsContract.isHttp("https"));
        assertFalse(ApiWsContract.isHttp("ws"));
        assertTrue(ApiWsContract.isWs("ws"));
        assertTrue(ApiWsContract.isWs("wss"));
        assertFalse(ApiWsContract.isWs("https"));
    }

    @Test
    void absoluteUrlSchemeWinsInsideItsFamily() {
        assertEquals("https", ApiWsContract.alignWithUrl("http", "https://api.example/v1"));
        assertEquals("http", ApiWsContract.alignWithUrl("https", "http://api.example/v1"));
        assertEquals("wss", ApiWsContract.alignWithUrl("ws", "wss://api.example/ws"));
        // path segments and unknown schemes keep the caller's value untouched
        assertEquals("http", ApiWsContract.alignWithUrl("http", "/orders/1"));
        assertEquals("ws", ApiWsContract.alignWithUrl("ws", "ftp://x/y"));
        assertEquals("http", ApiWsContract.alignWithUrl("http", null));
    }
}
