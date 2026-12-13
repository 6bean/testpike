package com.sixbean.testpike.aiservice.llm.pipeline;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 contract for the pre-send reasoning-input redaction gate (behaviour
 * kernel second round, item 2): every reasoning payload leaves the system
 * through one masking source — credential / identity forms are replaced
 * before the provider ever sees them, ordinary requirement text passes
 * untouched (the vocabulary is deliberately narrow). The former hot door
 * switch was retired via the switch-debt ledger: masking is unconditional,
 * and the retirement probe below pins the never-read shape so a residual
 * config row can never regain a consumer.
 */
class RedactGateTest {

    @Test
    void credentialFormsAreMaskedBeforeSend() {
        String payload = """
                登录接口联调资料：sk-proj-QF3mBx7vN2rT8wY1cZ6dK9aL 备用 AKIAIOSFODNN7EXAMPLE
                测试账号 password=Adm1nPass99 会话 token=eyJhbGciOiJIUzI1NiIs.rL0k.pQ2""";
        String masked = RedactGate.redactOutbound(null, payload);
        assertFalse(masked.contains("sk-proj-QF3mBx7vN2rT8wY1cZ6dK9aL"), "api-key form must be masked");
        assertFalse(masked.contains("AKIAIOSFODNN7EXAMPLE"), "cloud access-key form must be masked");
        assertFalse(masked.contains("Adm1nPass99"), "assignment-form secret value must be masked");
        assertFalse(masked.contains("eyJhbGciOiJIUzI1NiIs.rL0k.pQ2"), "assignment-form token value must be masked");
        assertTrue(masked.contains(RedactGate.MASK_MARK), "masking must leave a visible mask marker");
        assertTrue(masked.contains("登录接口联调资料"), "ordinary wording must survive untouched (narrow over greedy)"); // no-cjk-keep: production corpus pin - non-sensitive Chinese requirement text must pass the gate byte-identical
    }

    @Test
    void identityNumberFormsAreMaskedBeforeSend() {
        String payload = "Operator record 110101199003078515, backup mobile 13800138000 and landline 021-54321000";
        String masked = RedactGate.redactOutbound(null, payload);
        assertFalse(masked.contains("110101199003078515"), "identity-card form must be masked");
        assertFalse(masked.contains("13800138000"), "mobile-number form must be masked");
        assertTrue(masked.contains("Operator record"), "surrounding wording must be kept");
    }

    @Test
    void ordinaryRequirementTextPassesUntouched() {
        String payload = "Requirement: username password length is 6-20 characters, the password must mix uppercase, lowercase and digits; "
                + "the mobile field keeps an 11-digit format check; the api token mechanism follows the current framework doc.";
        assertEquals(payload, RedactGate.redactOutbound(null, payload),
                "clean requirement text must pass untouched (narrow form set)");
    }

    @Test
    void retiredSwitchKeyHasNoReaderInProductionSources() throws Exception {
        // Retirement probe: pin the never-read shape so a residual config row
        // can never regain a consumer.
        java.nio.file.Path mainSources = java.nio.file.Paths.get("src/main/java");
        try (var stream = java.nio.file.Files.walk(mainSources)) {
            var offenders = stream
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        try {
                            return java.nio.file.Files.readString(p)
                                    .contains("ai.llm.redact-enabled");
                        } catch (java.io.IOException readFailure) {
                            throw new IllegalStateException(readFailure);
                        }
                    })
                    .toList();
            assertTrue(offenders.isEmpty(),
                    "retired key must not be read anywhere in production sources: " + offenders);
        }
    }

    @Test
    void governanceKeyAddsHotCustomFormsAndSurvivesBadRegex() {
        String patterns = "internal-code=PRJ-\\d{4}\nbroken-form=((unclosed";
        String payload = "case ownership for canary batch PRJ-2611 follows";
        String masked = RedactGate.redactOutbound(patterns, payload);
        assertFalse(masked.contains("PRJ-2611"), "hot-reload word form must take effect");
        assertTrue(masked.contains("internal-code"), "mask marker must carry the form name");
        // The invalid line must not take the send path down: the good form
        // still masks while built-ins keep working alongside.
        String both = RedactGate.redactOutbound(patterns, "PRJ-2611 mobile 13800138000");
        assertFalse(both.contains("13800138000"), "built-in forms keep working alongside hot-reload config");
        assertFalse(both.contains("PRJ-2611"));
    }

    @Test
    void maskingIsIdempotentOnAlreadyMaskedText() {
        String once = RedactGate.redactOutbound(null, "mobile 13800138000 already registered");
        String twice = RedactGate.redactOutbound(null, once);
        assertEquals(once, twice, "replaying the mask must not nest markers");
    }
}
