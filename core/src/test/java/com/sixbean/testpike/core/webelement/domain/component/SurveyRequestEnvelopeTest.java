package com.sixbean.testpike.core.webelement.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Request envelope contract: method whitelist, header ceiling with secret
 * masking, mutual exclusion of JSON and form bodies with a byte ceiling, and
 * the login-state binding rule. The masked JSON is the only value downstream
 * storage may carry, so the masking proof runs on that exact string.
 */
@SpringBootTest(classes = CoreApplication.class)
class SurveyRequestEnvelopeTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private SurveyRequestEnvelope envelope;

    @Autowired
    private ConfigCacheHolder configCacheHolder;

    @AfterEach
    void clearKeys() {
        configCacheHolder.put(SurveyRequestEnvelope.HEADERS_MAX_KEY, "");
        configCacheHolder.put(SurveyRequestEnvelope.BODY_MAX_BYTES_KEY, "");
    }

    @Test
    void blankFormYieldsGetWithoutAuth() {
        SurveyRequestSnapshot snapshot = envelope.build(null, null, null, null, null, null);

        assertEquals("GET", snapshot.method());
        assertEquals("none", snapshot.authMode());
        assertNull(snapshot.loginStateName());
        assertFalse(snapshot.loginStateBound());
        assertEquals(Map.of(), snapshot.headers());
        assertEquals(Map.of(), snapshot.formFields());
    }

    @Test
    void methodIsNormalizedAndWhitelisted() {
        SurveyRequestSnapshot snapshot = envelope.build(" post ", null, null, null, null, null);
        assertEquals("POST", snapshot.method());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> envelope.build("BREW", null, null, null, null, null));
        assertEquals("webelement.survey.method_unsupported", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("BREW"),
                "refusal must name the submitted value, actual=" + refusal.getMessage());
    }

    @Test
    void sensitiveHeaderValuesAreMaskedAndOthersKept() throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Authorization", "Bearer sk-live-123");
        headers.put("Cookie", "session=abc");
        headers.put("X-Api-Key", "key-456");

        SurveyRequestSnapshot snapshot = envelope.build("POST", headers, "{\"ok\":true}",
                null, null, null);

        JsonNode masked = MAPPER.readTree(snapshot.maskedJson());
        assertEquals("POST", masked.path("method").asText());
        assertEquals("application/json", masked.path("headers").path("Content-Type").asText());
        assertEquals(SurveyRequestEnvelope.MASK, masked.path("headers").path("Authorization").asText());
        assertEquals(SurveyRequestEnvelope.MASK, masked.path("headers").path("Cookie").asText());
        assertEquals(SurveyRequestEnvelope.MASK, masked.path("headers").path("X-Api-Key").asText());
        String raw = snapshot.maskedJson();
        assertFalse(raw.contains("sk-live-123"), "stored copy must not carry the secret");
        assertFalse(raw.contains("session=abc"), "stored copy must not carry the cookie");
        assertEquals("Bearer sk-live-123", snapshot.headers().get("Authorization"),
                "executor face keeps the submitted value");
    }

    @Test
    void headerCeilingComesFromInstallKey() {
        configCacheHolder.put(SurveyRequestEnvelope.HEADERS_MAX_KEY, "2");
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("A", "1");
        headers.put("B", "2");
        headers.put("C", "3");

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> envelope.build("GET", headers, null, null, null, null));
        assertEquals("webelement.survey.headers_too_many", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains(SurveyRequestEnvelope.HEADERS_MAX_KEY),
                "refusal must name the install key, actual=" + refusal.getMessage());
    }

    @Test
    void jsonAndFormBodiesAreMutuallyExclusive() {
        Map<String, String> form = Map.of("user", "tester");
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> envelope.build("POST", null, "{\"user\":\"tester\"}", form, null, null));
        assertEquals("webelement.survey.body_ambiguous", refusal.getMessageKey());
    }

    @Test
    void bodyCeilingCountsUtf8BytesAndComesFromInstallKey() {
        configCacheHolder.put(SurveyRequestEnvelope.BODY_MAX_BYTES_KEY, "8");
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> envelope.build("POST", null, "{\"a\":1,\"b\":2}", null, null, null));
        assertEquals("webelement.survey.body_too_large", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains(SurveyRequestEnvelope.BODY_MAX_BYTES_KEY),
                "refusal must name the install key, actual=" + refusal.getMessage());
    }

    @Test
    void malformedJsonBodyIsRefused() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> envelope.build("PUT", null, "{\"a\":}", null, null, null));
        assertEquals("webelement.survey.body_invalid", refusal.getMessageKey());
    }

    @Test
    void sensitiveBodyFieldsAreMaskedRecursively() throws Exception {
        String body = "{\"user\":\"tester\",\"auth\":{\"password\":\"p@ss\"},\"items\":[{\"token\":\"t-1\"}]}";

        SurveyRequestSnapshot snapshot = envelope.build("POST", null, body, null, null, null);

        JsonNode masked = MAPPER.readTree(snapshot.maskedJson()).path("body");
        assertEquals("tester", masked.path("user").asText());
        assertEquals(SurveyRequestEnvelope.MASK, masked.path("auth").path("password").asText());
        assertEquals(SurveyRequestEnvelope.MASK, masked.path("items").get(0).path("token").asText());
        assertFalse(snapshot.maskedJson().contains("p@ss"));
        assertFalse(snapshot.maskedJson().contains("t-1"));
        assertTrue(snapshot.bodyJson().contains("p@ss"),
                "executor face keeps the authored body");
    }

    @Test
    void formBodyMasksSensitiveFields() throws Exception {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("user", "tester");
        form.put("password", "p@ss");

        SurveyRequestSnapshot snapshot = envelope.build("POST", null, null, form, null, null);

        JsonNode masked = MAPPER.readTree(snapshot.maskedJson());
        assertEquals("tester", masked.path("form").path("user").asText());
        assertEquals(SurveyRequestEnvelope.MASK, masked.path("form").path("password").asText());
    }

    @Test
    void loginStateModeRequiresStateNameAndCarriesItMaskedSafe() throws Exception {
        Map<String, String> noName = new LinkedHashMap<>();
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> envelope.build("GET", noName, null, null, "login-state", "  "));
        assertEquals("webelement.survey.login_state_required", refusal.getMessageKey());

        ServiceException badMode = assertThrows(ServiceException.class,
                () -> envelope.build("GET", noName, null, null, "session", "ops"));
        assertEquals("webelement.survey.auth_mode_invalid", badMode.getMessageKey());

        SurveyRequestSnapshot snapshot = envelope.build("GET", noName, null, null,
                "login-state", " ops-account ");
        assertTrue(snapshot.loginStateBound());
        assertEquals("ops-account", snapshot.loginStateName());
        JsonNode auth = MAPPER.readTree(snapshot.maskedJson()).path("auth");
        assertEquals("login-state", auth.path("mode").asText());
        assertEquals("ops-account", auth.path("loginStateName").asText());
    }

    @Test
    void snapshotMapsAreImmutableAgainstLaterCallerEdits() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("A", "1");

        SurveyRequestSnapshot snapshot = envelope.build("GET", headers, null, null, null, null);
        headers.put("B", "2");

        assertEquals(Map.of("A", "1"), snapshot.headers());
        assertEquals(1, snapshot.headers().size());
    }
}
