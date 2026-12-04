package com.sixbean.testpike.common.util;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Lowercase hex sha256 digest of raw bytes — the single implementation of the
 * content-hash key. Upload dedupe and embedded-picture asset dedupe both
 * consume this source; a second digest helper must never appear (one hash
 * rule per repository, the second consumer delegates here instead of copying).
 */
public final class Sha256Hex {

    private Sha256Hex() {
    }

    /** Hex digest of {@code content}; SHA-256 is mandated by the JVM spec. */
    public static String of(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest.digest(content)) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available in every JVM", e);
        }
    }
}
