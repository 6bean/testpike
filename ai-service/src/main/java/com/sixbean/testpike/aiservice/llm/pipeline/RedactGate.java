package com.sixbean.testpike.aiservice.llm.pipeline;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pre-send reasoning-input redaction gate (behaviour kernel second round,
 * item 2): every reasoning payload leaves the system through this one
 * masking source. Credential / identity word forms detected in the outbound
 * text are replaced by labelled mask markers before the provider ever sees
 * them — stored originals are untouched, only the send payload is
 * <p>Three reasoning surfaces are wired to this piece: the dialog free-text
 * prompt, the image-observation blocks, and the generation-domain
 * built-in forms only fire on unambiguous credential/identity shapes, and
 * boundary samples are drained through the golden set, so ordinary
 * requirement text passes byte-identical.
 * <p>Masking is unconditional: the former hot door switch was retired under
 * the switch-debt ledger because its off shape either leaked the detected
 * sensitive span or refused the send outright — both worse for the user than
 * always masking, so no legible off-state scenario existed to keep.
 * <p>Pure resolution — the caller owns the governance read (hot per send,
 * no caching) and passes the raw value in, same posture as the other L0
 * pipeline pieces.
 */
public final class RedactGate {

    /**
 * Governance key for the word-form set: one extra form per line as
 * are skipped (never takes the send path down). Hot read per send.
 */
    public static final String KEY_PATTERNS = "ai.llm.redact.patterns";

    /** Prefix shared by every mask marker (asserted by surface wiring). */
    public static final String MASK_MARK = "【已脱敏";

    private static final Logger LOG = LoggerFactory.getLogger(RedactGate.class);

    /**
     * Built-in conservative forms. Order matters: the identity-card rule
     * runs before the mobile rule so the 18-digit span masks as one form;
     * lookarounds keep either rule from cutting into longer digit runs.
     */
    private static final List<RedactRule> BUILTIN_FORMS = List.of(
            new RedactRule("API密钥",
                    Pattern.compile("(?i)\\bsk-[A-Za-z0-9][A-Za-z0-9_\\-]{15,}")),
            new RedactRule("云访问密钥",
                    Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b")),
            new RedactRule("密钥赋值",
                    Pattern.compile("(?i)(?:password|passwd|pwd|secret|token|api[_ -]?key"
                            + "|access[_ -]?key|密码|口令|密钥)\\s*[=:：]\\s*[\\w\\-./+=@]{8,}")),
            new RedactRule("身份证号",
                    Pattern.compile("(?<!\\d)\\d{6}(?:19|20)\\d{2}(?:0[1-9]|1[0-2])"
                            + "(?:0[1-9]|[12]\\d|3[01])\\d{3}[\\dXx](?!\\d)")),
            new RedactRule("手机号",
                    Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)")));

    private RedactGate() {
    }

    /**
     * The one pre-send transform every reasoning surface calls before its
     * payload leaves the system: every detected form span is masked, always.
     */
    public static String redactOutbound(String rawCustomForms, String payload) {
        if (payload == null || payload.isEmpty()) {
            return payload;
        }
        return mask(rawCustomForms, payload);
    }

    /** Replaces every detected form span with its labelled mask marker. */
    public static String mask(String rawCustomForms, String text) {
        String masked = text;
        int hits = 0;
        for (RedactRule rule : rules(rawCustomForms)) {
            Matcher matcher = rule.pattern().matcher(masked);
            if (!matcher.find()) {
                continue;
            }
            StringBuilder rebuilt = new StringBuilder();
            do {
                matcher.appendReplacement(rebuilt,
                        Matcher.quoteReplacement(maskMarker(rule.form())));
                hits++;
            } while (matcher.find());
            matcher.appendTail(rebuilt);
            masked = rebuilt.toString();
        }
        if (hits > 0) {
            // Counts only — the payload (and anything it carried) never
            // enters the log line.
            LOG.info("Inference input redacted before sending: {} sensitive patterns masked", hits);
        }
        return masked;
    }

    /**
 * Effective vocabulary: the built-in set plus hot governance lines
 * a broken governance edit must never take the send path down, and it
 * must never silently widen into "no masking" either, so the built-in
 * forms stay in force regardless.
 */
    private static List<RedactRule> rules(String rawCustomForms) {
        if (rawCustomForms == null || rawCustomForms.isBlank()) {
            return BUILTIN_FORMS;
        }
        List<RedactRule> merged = new ArrayList<>(BUILTIN_FORMS);
        for (String line : rawCustomForms.lines().toList()) {
            String entry = line.strip();
            if (entry.isEmpty()) {
                continue;
            }
            int split = entry.indexOf('=');
            if (split < 1 || split == entry.length() - 1) {
                LOG.warn("Redaction pattern governance key line not parseable (expected name=regex), line ignored: {}", entry);
                continue;
            }
            try {
                merged.add(new RedactRule(entry.substring(0, split).strip(),
                        Pattern.compile(entry.substring(split + 1).strip())));
            } catch (RuntimeException badRegex) {
                LOG.warn("Redaction pattern governance key regex does not compile, line ignored: {} ({})", entry,
                        badRegex.getMessage());
            }
        }
        return merged;
    }

    private static String maskMarker(String form) {
        return MASK_MARK + "：" + form + "】";
    }
}
