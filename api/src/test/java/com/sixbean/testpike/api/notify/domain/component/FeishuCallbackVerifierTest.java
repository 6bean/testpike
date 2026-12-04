package com.sixbean.testpike.api.notify.domain.component;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


class FeishuCallbackVerifierTest {

    private static final String KEY = "unit-test-encrypt-key";

    @Test
    void validSignaturePasses_verificationMatchesOfficialAlgorithm() {
        String ts = String.valueOf(System.currentTimeMillis() / 1000);
        String nonce = "nonce-1";
        String body = "{\"event_id\":\"e1\"}";
        String sig = FeishuCallbackVerifier.sign(ts, nonce, body, KEY);
        FeishuCallbackVerifier verifier = new FeishuCallbackVerifier(() -> KEY);
        assertTrue(verifier.verify(ts, nonce, body, sig));
        assertEquals(44, sig.length(), "Base64 length of HMAC-SHA256 = 44");
    }

    @Test
    void tamperedBodyFailsVerification() {
        String ts = String.valueOf(System.currentTimeMillis() / 1000);
        String sig = FeishuCallbackVerifier.sign(ts, "n", "original", KEY);
        FeishuCallbackVerifier verifier = new FeishuCallbackVerifier(() -> KEY);
        assertFalse(verifier.verify(ts, "n", "tampered", sig), "the body is part of the signature, tampering must be denied");
    }

    @Test
    void missingOrBlankKeyDeniesEveryCallback() {
        String ts = String.valueOf(System.currentTimeMillis() / 1000);
        String sig = FeishuCallbackVerifier.sign(ts, "n", "b", KEY);
        assertFalse(new FeishuCallbackVerifier(() -> "").verify(ts, "n", "b", sig),
                "no configured key = every callback is denied");
        assertFalse(new FeishuCallbackVerifier(() -> null).verify(ts, "n", "b", sig));
    }

    @Test
    void timestampOutsideWindowDenied_windowAcceptsSecondsAndMillis() {
        FeishuCallbackVerifier verifier = new FeishuCallbackVerifier(() -> KEY);
        long now = System.currentTimeMillis() / 1000;
        assertTrue(verifier.verifyTimestamp(String.valueOf(now)), "current second-level timestamp is inside the window");
        assertTrue(verifier.verifyTimestamp(String.valueOf(now * 1000)), "millisecond unit is accepted");
        assertFalse(verifier.verifyTimestamp(String.valueOf(now - 301)), "beyond the 5min tolerance = denied");
        assertFalse(verifier.verifyTimestamp(String.valueOf(now + Duration.ofMinutes(6).toSeconds())),
                "future timestamp beyond the tolerance = denied");
        assertFalse(verifier.verifyTimestamp("abc"), "non-numeric = denied");
        assertFalse(verifier.verifyTimestamp(""), "empty = denied");
    }

    @Test
    void signaturesFromDifferentKeysAreNotInterchangeable() {
        String ts = String.valueOf(System.currentTimeMillis() / 1000);
        String sigOtherKey = FeishuCallbackVerifier.sign(ts, "n", "b", "other-key");
        FeishuCallbackVerifier verifier = new FeishuCallbackVerifier(() -> KEY);
        assertFalse(verifier.verify(ts, "n", "b", sigOtherKey));
        assertNotEquals(sigOtherKey, FeishuCallbackVerifier.sign(ts, "n", "b", KEY));
    }

    @Test
    void invalidBase64SignatureIsDeniedWithoutPropagating() {
        String ts = String.valueOf(System.currentTimeMillis() / 1000);
        FeishuCallbackVerifier verifier = new FeishuCallbackVerifier(() -> KEY);
        assertFalse(verifier.verify(ts, "n", "b", "!!!not-base64!!!"),
                "a decode error counts as verification failure and must never break out of the callback endpoint");
    }
}
