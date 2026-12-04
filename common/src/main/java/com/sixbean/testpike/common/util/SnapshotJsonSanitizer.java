package com.sixbean.testpike.common.util;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


public final class SnapshotJsonSanitizer {

    
    private static final List<String> SENSITIVE_KEY_TOKENS = List.of(
            "authorization", "authenticate", "cookie", "password", "token", "secret", "apikey");

    
    public static final String MASKED = "***MASKED***";

    
    private static final String[] AUTH_SCHEME_PREFIXES = {"bearer ", "basic ", "digest ", "token "};

    
    private static final String DOM_SNAPSHOT_KEY = "domSnapshot";

    private SnapshotJsonSanitizer() {
    }

    
    public static Object sanitizeDeep(Object value, ObjectMapper objectMapper) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> {
                String key = String.valueOf(k);
                if (DOM_SNAPSHOT_KEY.equals(key)) {
                    return;
                }
                if (isSensitiveKey(key)) {
                    out.put(key, maskValue(v));
                } else {
                    out.put(key, sanitizeDeep(v, objectMapper));
                }
            });
            return out;
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            list.forEach(item -> out.add(sanitizeDeep(item, objectMapper)));
            return out;
        }
        if (value instanceof String s) {
            String valueFormMasked = maskValueForm(s);
            if (valueFormMasked != null) {
                return valueFormMasked;
            }
            String trimmed = s.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                try {
                    return sanitizeDeep(objectMapper.readValue(trimmed, Object.class), objectMapper);
                } catch (Exception ignored) {
                }
            }
            return DesensitizeUtils.maskText(s);
        }
        return value;
    }

    
    private static boolean isSensitiveKey(String key) {
        String normalized = key.toLowerCase().replace("_", "").replace("-", "").replace(" ", "");
        return SENSITIVE_KEY_TOKENS.stream().anyMatch(normalized::contains);
    }

    /**
     * Value-form redaction: a credential is judged by its shape as well as by the
     * key name, because request headers can be named freely (an {@code X-Cred-Embedded}
     * row still transports a bearer token) and a captured body may echo a JWT under
     * an innocuous key. Scheme prefixes keep their label so the audit trail still
     * shows which auth form was used; the credential itself is never retained.
     * Returns null when the text carries no credential shape.
     */
    private static String maskValueForm(String text) {
        String trimmed = text.trim();
        if (isJwtShaped(trimmed)) {
            return MASKED;
        }
        for (String scheme : AUTH_SCHEME_PREFIXES) {
            if (trimmed.length() <= scheme.length()
                    || !trimmed.regionMatches(true, 0, scheme, 0, scheme.length())) {
                continue;
            }
            String token = trimmed.substring(scheme.length());
            // A real scheme credential is one whitespace-free run; prose such as
            // "token of appreciation" keeps its word gap and is left untouched.
            if (token.length() >= 6 && token.indexOf(' ') < 0 && token.indexOf('\t') < 0) {
                return trimmed.substring(0, scheme.length()) + MASKED;
            }
        }
        return null;
    }

    /** Three base64url segments whose header decodes from a JSON object prefix ("eyJ"). */
    private static boolean isJwtShaped(String text) {
        String[] parts = text.split("\\.", -1);
        if (parts.length != 3 || !parts[0].startsWith("eyJ")) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty()) {
                return false;
            }
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                boolean allowed = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                        || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '=';
                if (!allowed) {
                    return false;
                }
            }
        }
        return true;
    }

    
    private static Object maskValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String s && !s.isBlank()) {
            for (String scheme : AUTH_SCHEME_PREFIXES) {
                if (s.length() > scheme.length()
                        && s.substring(0, scheme.length()).equalsIgnoreCase(scheme)) {
                    return s.substring(0, scheme.length()) + MASKED;
                }
            }
        }
        return MASKED;
    }
}
